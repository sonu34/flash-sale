package com.flashsale.orderworker.service;

import com.flashsale.common.event.OrderCreatedEvent;
import com.flashsale.orderworker.domain.OrderStatus;
import com.flashsale.orderworker.repository.InventoryRepository;
import com.flashsale.orderworker.repository.OrderRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.ZoneOffset;

/**
 * The worker's DB transactions, each short and with no remote calls inside, so the
 * inventory row lock is held for milliseconds.
 */
@Service
@RequiredArgsConstructor
public class OrderTransactions {

	public enum Placement { RESERVED, SOLD_OUT }

	private final JdbcTemplate jdbc;
	private final InventoryRepository inventory;
	private final OrderRepository orders;

	/**
	 * Inserts the order as PENDING and takes one unit of DB stock, atomically.
	 * If the DB has no stock left the order is kept, as FAILED.
	 *
	 * @throws DuplicateKeyException if the order (or its idempotency key, or an order
	 *                               by the same user for this sale) already exists;
	 *                               nothing is changed then
	 */
	@Transactional
	public Placement placeOrder(long orderId, OrderCreatedEvent event) {
		// Plain JDBC on purpose: a JPA insert reports duplicates as DataIntegrityViolationException,
		// while JdbcTemplate maps MySQL error 1062 to DuplicateKeyException.
		jdbc.update("""
				INSERT INTO orders (id, idempotency_key, user_id, sale_id, status, created_at)
				VALUES (?, ?, ?, ?, ?, ?)""",
				orderId, event.idempotencyKey(), event.userId(), event.saleId(),
				OrderStatus.PENDING.name(),
				// UTC LocalDateTime, matching hibernate.jdbc.time_zone=UTC. A java.sql.Timestamp would be
				// written in the JVM's default zone and read back shifted by Hibernate.
				LocalDateTime.ofInstant(event.createdAt(), ZoneOffset.UTC));

		if (inventory.decrementAvailable(event.saleId()) == 1) {
			return Placement.RESERVED;
		}
		orders.updateStatus(orderId, OrderStatus.PENDING, OrderStatus.FAILED);
		return Placement.SOLD_OUT;
	}

	/** @return false if the order was no longer PENDING (already settled) */
	@Transactional
	public boolean markPaid(long orderId) {
		return orders.updateStatus(orderId, OrderStatus.PENDING, OrderStatus.PAID) == 1;
	}

	/**
	 * Marks the order FAILED and gives its unit back to DB stock. The status guard
	 * makes this happen at most once per order, however often it is called.
	 *
	 * @return true if this call did the compensation
	 */
	@Transactional
	public boolean markFailedAndRestock(long orderId, long saleId) {
		if (orders.updateStatus(orderId, OrderStatus.PENDING, OrderStatus.FAILED) == 0) {
			return false;
		}
		inventory.incrementAvailable(saleId);
		return true;
	}
}
