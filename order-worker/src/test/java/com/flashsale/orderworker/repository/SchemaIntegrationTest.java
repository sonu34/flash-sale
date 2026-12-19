package com.flashsale.orderworker.repository;

import com.flashsale.orderworker.WorkerIntegrationTest;
import com.flashsale.orderworker.domain.Inventory;
import com.flashsale.orderworker.domain.Order;
import com.flashsale.orderworker.domain.OrderStatus;
import com.flashsale.orderworker.domain.Sale;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@WorkerIntegrationTest
class SchemaIntegrationTest {

	@Autowired SaleRepository sales;
	@Autowired InventoryRepository inventory;
	@Autowired OrderRepository orders;
	@Autowired JdbcTemplate jdbc;

	private long saleId;

	@BeforeEach
	void setUp() {
		jdbc.update("DELETE FROM orders");
		jdbc.update("DELETE FROM inventory");
		jdbc.update("DELETE FROM sales");
		Instant start = Instant.now().truncatedTo(ChronoUnit.MICROS);
		saleId = sales.save(Sale.builder()
				.productName("Phone")
				.price(new BigDecimal("499.99"))
				.totalStock(10)
				.startTime(start)
				.endTime(start.plus(1, ChronoUnit.HOURS))
				.build()).getId();
		inventory.save(Inventory.builder().saleId(saleId).available(10).build());
	}

	private static final AtomicLong IDS = new AtomicLong(1);

	private static Order order(String idempotencyKey, String userId, long saleId) {
		return Order.builder()
				.id(IDS.getAndIncrement())
				.idempotencyKey(idempotencyKey)
				.userId(userId)
				.saleId(saleId)
				.status(OrderStatus.PENDING)
				.createdAt(Instant.now())
				.build();
	}

	@Test
	void persistsAndReadsBackAllColumns() {
		Instant created = Instant.parse("2026-12-19T10:15:30.123456Z");
		long id = orders.save(Order.builder()
				.id(IDS.getAndIncrement())
				.idempotencyKey("key-1").userId("user-1").saleId(saleId)
				.status(OrderStatus.PENDING).createdAt(created)
				.build()).getId();

		Order found = orders.findById(id).orElseThrow();
		assertThat(found.getIdempotencyKey()).isEqualTo("key-1");
		assertThat(found.getStatus()).isEqualTo(OrderStatus.PENDING);
		assertThat(found.getCreatedAt()).isEqualTo(created); // DATETIME(6) keeps microseconds
		assertThat(orders.findByIdempotencyKey("key-1")).isPresent();
		assertThat(orders.existsByUserIdAndSaleId("user-1", saleId)).isTrue();

		Sale sale = sales.findById(saleId).orElseThrow();
		assertThat(sale.getPrice()).isEqualByComparingTo("499.99");
	}

	/*
	 * Note for the worker's duplicate handling: through JPA/Hibernate a unique-key
	 * violation surfaces as DataIntegrityViolationException, NOT its subclass
	 * DuplicateKeyException (that one only comes from JdbcTemplate). Catching
	 * DuplicateKeyException around a JPA save would miss duplicates.
	 */
	@Test
	void duplicateIdempotencyKeyIsRejected() {
		orders.saveAndFlush(order("same-key", "user-1", saleId));

		assertThatThrownBy(() -> orders.saveAndFlush(
				order("same-key", "user-2", saleId)))
				.isInstanceOf(DataIntegrityViolationException.class)
				.isNotInstanceOf(DuplicateKeyException.class)
				.hasMessageContaining("uk_orders_idempotency_key");
	}

	@Test
	void secondOrderForSameUserAndSaleIsRejected() {
		orders.saveAndFlush(order("key-a", "user-1", saleId));

		assertThatThrownBy(() -> orders.saveAndFlush(
				order("key-b", "user-1", saleId)))
				.isInstanceOf(DataIntegrityViolationException.class)
				.hasMessageContaining("uk_orders_user_sale");
	}

	@Test
	void checkConstraintRejectsNegativeStock() {
		// Spring has no mapping for MySQL error 3819, so this is an UncategorizedSQLException.
		assertThatThrownBy(() -> jdbc.update("UPDATE inventory SET available = -1 WHERE sale_id = ?", saleId))
				.isInstanceOf(DataAccessException.class)
				.hasMessageContaining("chk_inventory_available");
	}

	@Test
	void orderForUnknownSaleIsRejected() {
		assertThatThrownBy(() -> orders.saveAndFlush(
				order("key-x", "user-1", saleId + 999)))
				.isInstanceOf(DataIntegrityViolationException.class);
	}

	@Test
	void decrementStopsAtZeroAndIncrementRestores() {
		jdbc.update("UPDATE inventory SET available = 1 WHERE sale_id = ?", saleId);

		assertThat(inventory.decrementAvailable(saleId)).isEqualTo(1);
		assertThat(inventory.decrementAvailable(saleId)).isZero();
		assertThat(inventory.findById(saleId).orElseThrow().getAvailable()).isZero();

		assertThat(inventory.incrementAvailable(saleId)).isEqualTo(1);
		Inventory row = inventory.findById(saleId).orElseThrow();
		assertThat(row.getAvailable()).isEqualTo(1);
		assertThat(row.getVersion()).isEqualTo(2);
	}

	@Test
	void schemaUsesInnoDbAndUtf8mb4() {
		var rows = jdbc.queryForList("""
				SELECT table_name, engine, table_collation FROM information_schema.tables
				 WHERE table_schema = DATABASE() AND table_name IN ('sales', 'inventory', 'orders')""");
		assertThat(rows).hasSize(3).allSatisfy(r -> {
			assertThat(r.get("ENGINE")).isEqualTo("InnoDB");
			assertThat((String) r.get("TABLE_COLLATION")).startsWith("utf8mb4");
		});
	}
}
