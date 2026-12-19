package com.flashsale.orderworker.service;

import com.flashsale.common.event.OrderCreatedEvent;
import com.flashsale.orderworker.consumer.InvalidOrderEventException;
import com.flashsale.orderworker.domain.Order;
import com.flashsale.orderworker.domain.OrderStatus;
import com.flashsale.orderworker.payment.PaymentService;
import com.flashsale.orderworker.repository.OrderRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

import java.util.Optional;

/**
 * Processes one OrderCreatedEvent. Safe to run any number of times for the same
 * event: every step is guarded by a unique key or a status check.
 *
 * <ol>
 *   <li>Tx 1: insert order PENDING + decrement DB inventory (or FAILED if DB is sold out).</li>
 *   <li>Charge the payment, outside any transaction.</li>
 *   <li>Tx 2: PAID, or FAILED + DB restock; then restock Redis.</li>
 *   <li>Record the final status in the Redis idempotency record (for replayed buys).</li>
 * </ol>
 * Redis writes happen after the DB commit. If one fails, the record is retried and the
 * duplicate path re-records the status of the already-settled order.
 * The caller acks the Kafka record only after this returns.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OrderProcessor {

	private final OrderTransactions transactions;
	private final OrderRepository orders;
	private final PaymentService payments;
	private final RedisStockService redisStock;

	public void process(OrderCreatedEvent event) {
		long orderId = validate(event);
		try {
			if (transactions.placeOrder(orderId, event) == OrderTransactions.Placement.SOLD_OUT) {
				// Redis let this through but the DB has no stock (they diverged, e.g. a publish that
				// timed out but was delivered). No Redis restock: that would re-open the gap.
				redisStock.recordStatus(event.idempotencyKey(), orderId, OrderStatus.FAILED);
				log.warn("DB inventory exhausted; orderId={} saleId={} marked FAILED", orderId, event.saleId());
				return;
			}
		} catch (DuplicateKeyException e) {
			if (!handleDuplicate(orderId, event)) {
				return;
			}
		}
		settlePayment(orderId, event);
	}

	/** @return true if payment still has to run for this (redelivered, still PENDING) order */
	private boolean handleDuplicate(long orderId, OrderCreatedEvent event) {
		Optional<Order> existing = orders.findById(orderId);
		if (existing.isEmpty()) {
			// A different order already holds this idempotency key or this user's slot for the
			// sale. Redis should have prevented that, so it lost data; this order is rejected.
			log.error("Rejected orderId={}: conflicts with another order (idempotencyKey={}, userId={}, saleId={})",
					orderId, event.idempotencyKey(), event.userId(), event.saleId());
			return false;
		}
		OrderStatus status = existing.get().getStatus();
		if (status != OrderStatus.PENDING) {
			// Re-record it: a previous attempt may have committed but failed to reach Redis.
			redisStock.recordStatus(event.idempotencyKey(), orderId, status);
			log.info("Duplicate event for orderId={} (already {}); skipping", orderId, status);
			return false;
		}
		// Inserted by an earlier delivery that crashed or failed before payment settled.
		log.info("Duplicate event for PENDING orderId={}; resuming payment", orderId);
		return true;
	}

	private void settlePayment(long orderId, OrderCreatedEvent event) {
		if (payments.charge(orderId, event.userId(), event.saleId())) {
			if (transactions.markPaid(orderId)) {
				// Only if this call settled it; otherwise whoever did records its own status.
				redisStock.recordStatus(event.idempotencyKey(), orderId, OrderStatus.PAID);
				log.info("Order {} PAID", orderId);
			}
			return;
		}
		if (transactions.markFailedAndRestock(orderId, event.saleId())) {
			// After the DB commit: if this fails, the record is retried and the status
			// guard above skips the DB part, so the Redis restock is the only thing lost.
			redisStock.restock(event.saleId(), event.userId());
			redisStock.recordStatus(event.idempotencyKey(), orderId, OrderStatus.FAILED);
			log.info("Order {} FAILED (payment declined); stock restored in DB and Redis", orderId);
		}
	}

	private static long validate(OrderCreatedEvent event) {
		if (event.orderId() == null || event.userId() == null || event.idempotencyKey() == null
				|| event.createdAt() == null) {
			throw new InvalidOrderEventException("Missing fields in " + event);
		}
		try {
			return Long.parseLong(event.orderId());
		} catch (NumberFormatException e) {
			throw new InvalidOrderEventException("Non-numeric orderId in " + event);
		}
	}
}
