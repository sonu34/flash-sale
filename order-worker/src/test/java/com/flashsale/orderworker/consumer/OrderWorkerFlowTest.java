package com.flashsale.orderworker.consumer;

import com.flashsale.common.event.OrderCreatedEvent;
import com.flashsale.orderworker.ScriptedPaymentService;
import com.flashsale.orderworker.WorkerIntegrationTest;
import com.flashsale.orderworker.domain.Inventory;
import com.flashsale.orderworker.domain.OrderStatus;
import com.flashsale.orderworker.domain.Sale;
import com.flashsale.orderworker.repository.InventoryRepository;
import com.flashsale.orderworker.repository.OrderRepository;
import com.flashsale.orderworker.repository.SaleRepository;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import static com.flashsale.orderworker.KafkaTestSupport.awaitAllAcked;
import static com.flashsale.orderworker.KafkaTestSupport.readDlt;
import static com.flashsale.orderworker.KafkaTestSupport.send;
import static com.flashsale.orderworker.KafkaTestSupport.sendRaw;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * End to end through Kafka: an event is produced exactly as sale-api produces it,
 * and the worker's real listener, error handler and DLT handle it.
 */
@WorkerIntegrationTest
class OrderWorkerFlowTest {

	private static final AtomicLong ORDER_IDS = new AtomicLong(5_000_000);

	@Autowired SaleRepository sales;
	@Autowired InventoryRepository inventory;
	@Autowired OrderRepository orders;
	@Autowired StringRedisTemplate redis;
	@Autowired ScriptedPaymentService payments;

	/** A sale with {@code dbStock} in MySQL, as sale-api leaves Redis after reserving one unit for {@code buyer}. */
	private long saleWithReservation(int dbStock, int redisStockAfterReserve, String buyer) {
		Instant start = Instant.now().truncatedTo(ChronoUnit.MICROS);
		long saleId = sales.save(Sale.builder().productName("Item").price(new BigDecimal("10.00"))
				.totalStock(dbStock).startTime(start).endTime(start.plus(1, ChronoUnit.HOURS)).build()).getId();
		inventory.save(Inventory.builder().saleId(saleId).available(dbStock).build());
		redis.opsForValue().set("sale:" + saleId + ":stock", Integer.toString(redisStockAfterReserve));
		redis.opsForSet().add("sale:" + saleId + ":buyers", buyer);
		return saleId;
	}

	private static OrderCreatedEvent event(long saleId, String userId) {
		long orderId = ORDER_IDS.incrementAndGet();
		return new OrderCreatedEvent(Long.toString(orderId), saleId, userId, "idem-" + orderId, Instant.now());
	}

	private static long id(OrderCreatedEvent e) {
		return Long.parseLong(e.orderId());
	}

	private OrderStatus awaitFinalStatus(long orderId) {
		await().atMost(Duration.ofSeconds(20)).until(() -> orders.findById(orderId)
				.map(o -> o.getStatus() != OrderStatus.PENDING).orElse(false));
		return orders.findById(orderId).orElseThrow().getStatus();
	}

	/** The idempotency record sale-api's buy_reserve.lua leaves for this event. */
	private void seedIdempotencyRecord(OrderCreatedEvent e) {
		redis.opsForHash().putAll("idem:" + e.idempotencyKey(), java.util.Map.of(
				"order_id", e.orderId(), "user_id", e.userId(), "sale_id", Long.toString(e.saleId()),
				"status", "PENDING"));
	}

	private Object idemStatus(OrderCreatedEvent e) {
		return redis.opsForHash().get("idem:" + e.idempotencyKey(), "status");
	}

	private int dbStock(long saleId) {
		return inventory.findById(saleId).orElseThrow().getAvailable();
	}

	private String redisStock(long saleId) {
		return redis.opsForValue().get("sale:" + saleId + ":stock");
	}

	@Test
	void approvedPaymentMakesOrderPaid() {
		long saleId = saleWithReservation(10, 9, "alice");
		OrderCreatedEvent event = event(saleId, "alice");

		send(event);

		assertThat(awaitFinalStatus(id(event))).isEqualTo(OrderStatus.PAID);
		awaitAllAcked();
		var order = orders.findById(id(event)).orElseThrow();
		assertThat(order.getUserId()).isEqualTo("alice");
		assertThat(order.getIdempotencyKey()).isEqualTo(event.idempotencyKey());
		assertThat(order.getCreatedAt()).isEqualTo(event.createdAt().truncatedTo(ChronoUnit.MICROS));
		assertThat(dbStock(saleId)).isEqualTo(9);
		assertThat(redisStock(saleId)).isEqualTo("9"); // untouched by the worker
		assertThat(redis.opsForSet().isMember("sale:" + saleId + ":buyers", "alice")).isTrue();
	}

	@Test
	void finalStatusIsRecordedInIdempotencyRecord() {
		long saleId = saleWithReservation(10, 8, "erin");
		redis.opsForSet().add("sale:" + saleId + ":buyers", "decline-erin");
		OrderCreatedEvent paid = event(saleId, "erin");
		OrderCreatedEvent declined = event(saleId, "decline-erin");
		seedIdempotencyRecord(paid);
		seedIdempotencyRecord(declined);

		send(paid);
		send(declined);
		awaitAllAcked();

		assertThat(idemStatus(paid)).isEqualTo("PAID");
		assertThat(idemStatus(declined)).isEqualTo("FAILED");
	}

	@Test
	void statusIsNotWrittenToMissingOrForeignIdempotencyRecord() {
		long saleId = saleWithReservation(10, 8, "finn");
		redis.opsForSet().add("sale:" + saleId + ":buyers", "gina");
		OrderCreatedEvent expired = event(saleId, "finn");   // record expired (24h TTL)
		OrderCreatedEvent foreign = event(saleId, "gina");   // record holds another order id
		redis.opsForHash().putAll("idem:" + foreign.idempotencyKey(),
				java.util.Map.of("order_id", "42", "status", "PENDING"));

		send(expired);
		send(foreign);
		awaitAllAcked();

		assertThat(redis.hasKey("idem:" + expired.idempotencyKey())).isFalse(); // not recreated without TTL
		assertThat(idemStatus(foreign)).isEqualTo("PENDING");
	}

	@Test
	void duplicateEventReRecordsStatusOfSettledOrder() {
		long saleId = saleWithReservation(10, 9, "hank");
		OrderCreatedEvent event = event(saleId, "hank");
		seedIdempotencyRecord(event);
		send(event);
		awaitAllAcked();
		assertThat(idemStatus(event)).isEqualTo("PAID");

		// Simulate a Redis write lost after the DB commit; the redelivery repairs it.
		redis.opsForHash().put("idem:" + event.idempotencyKey(), "status", "PENDING");
		send(event);
		awaitAllAcked();

		assertThat(idemStatus(event)).isEqualTo("PAID");
		assertThat(payments.calls(id(event))).isEqualTo(1);
	}

	@Test
	void sameEventTwiceCreatesOneOrderAndTakesStockOnce() {
		long saleId = saleWithReservation(10, 9, "bob");
		OrderCreatedEvent event = event(saleId, "bob");

		send(event);
		send(event);
		awaitAllAcked(); // both records acked: the duplicate was handled, not retried

		assertThat(orders.countBySaleId(saleId)).isEqualTo(1);
		assertThat(orders.findById(id(event)).orElseThrow().getStatus()).isEqualTo(OrderStatus.PAID);
		assertThat(dbStock(saleId)).isEqualTo(9);
		assertThat(payments.calls(id(event))).isEqualTo(1); // the duplicate never reached payment
		assertThat(readDlt(v -> v.contains(event.orderId()), 0)).isEmpty();
	}

	@Test
	void declinedPaymentFailsOrderAndRestoresStockInDbAndRedis() {
		long saleId = saleWithReservation(10, 9, "decline-carol");
		OrderCreatedEvent event = event(saleId, "decline-carol");

		send(event);

		assertThat(awaitFinalStatus(id(event))).isEqualTo(OrderStatus.FAILED);
		awaitAllAcked();
		assertThat(dbStock(saleId)).isEqualTo(10);
		assertThat(redisStock(saleId)).isEqualTo("10");
		// The user may try again.
		assertThat(redis.opsForSet().isMember("sale:" + saleId + ":buyers", "decline-carol")).isFalse();
	}

	@Test
	void duplicateOfDeclinedOrderDoesNotRestockTwice() {
		long saleId = saleWithReservation(10, 9, "decline-dan");
		OrderCreatedEvent event = event(saleId, "decline-dan");

		send(event);
		send(event);
		awaitAllAcked();

		assertThat(orders.countBySaleId(saleId)).isEqualTo(1);
		assertThat(dbStock(saleId)).isEqualTo(10);
		assertThat(redisStock(saleId)).isEqualTo("10");
	}

	@Test
	void dbSoldOutFailsOrderWithoutPaymentOrRedisChange() {
		long saleId = saleWithReservation(0, 0, "erin"); // Redis and DB had diverged
		OrderCreatedEvent event = event(saleId, "erin");

		send(event);

		assertThat(awaitFinalStatus(id(event))).isEqualTo(OrderStatus.FAILED);
		awaitAllAcked();
		assertThat(dbStock(saleId)).isZero();
		assertThat(payments.calls(id(event))).isZero();
		assertThat(redisStock(saleId)).isEqualTo("0");
	}

	@Test
	void secondOrderForSameUserAndSaleIsRejected() {
		long saleId = saleWithReservation(10, 8, "frank");
		OrderCreatedEvent first = event(saleId, "frank");
		OrderCreatedEvent second = event(saleId, "frank"); // different order id and key

		send(first);
		send(second);
		awaitAllAcked();

		assertThat(orders.countBySaleId(saleId)).isEqualTo(1);
		assertThat(orders.existsById(id(first))).isTrue();
		assertThat(dbStock(saleId)).isEqualTo(9); // the rejected order's decrement rolled back
	}

	@Test
	void technicalFailureIsRetriedThreeTimesThenDeadLettered() {
		long saleId = saleWithReservation(10, 9, "explode-gina");
		OrderCreatedEvent event = event(saleId, "explode-gina");

		send(event);

		List<ConsumerRecord<String, String>> dlt = readDlt(v -> v.contains(event.orderId()), 1);
		assertThat(dlt).hasSize(1);
		ConsumerRecord<String, String> record = dlt.getFirst();
		assertThat(record.key()).isEqualTo(Long.toString(saleId));
		assertThat(record.value()).contains("\"idempotencyKey\":\"" + event.idempotencyKey() + "\"");
		assertThat(new String(record.headers().lastHeader("kafka_dlt-exception-message").value(),
				StandardCharsets.UTF_8)).contains("payment provider unavailable");
		assertThat(new String(record.headers().lastHeader("kafka_dlt-original-topic").value(),
				StandardCharsets.UTF_8)).isEqualTo("orders");

		awaitAllAcked(); // the DLT'd record's offset is committed: the partition moves on
		assertThat(payments.calls(id(event))).isEqualTo(4); // 1 attempt + 3 retries
		// Inserted on the first attempt, so it stays PENDING (stock held) for manual handling.
		assertThat(orders.findById(id(event)).orElseThrow().getStatus()).isEqualTo(OrderStatus.PENDING);
		assertThat(dbStock(saleId)).isEqualTo(9);
	}

	@Test
	void malformedRecordGoesStraightToDltAndDoesNotBlockThePartition() {
		long saleId = saleWithReservation(10, 9, "hank");
		String key = Long.toString(saleId); // same partition as the valid event below
		String poison = "{not json for sale " + saleId + "}";

		sendRaw(key, poison);
		OrderCreatedEvent valid = event(saleId, "hank");
		send(valid);

		assertThat(awaitFinalStatus(id(valid))).isEqualTo(OrderStatus.PAID);
		assertThat(readDlt(poison::equals, 1)).hasSize(1); // original bytes preserved
		awaitAllAcked();
	}

	@Test
	void invalidEventIsDeadLetteredWithoutRetries() {
		long saleId = saleWithReservation(10, 9, "ivan");
		OrderCreatedEvent bad = new OrderCreatedEvent("not-a-number-" + saleId, saleId, "ivan", "idem-bad-" + saleId,
				Instant.now());

		send(bad);

		assertThat(readDlt(v -> v.contains(bad.orderId()), 1)).hasSize(1);
		awaitAllAcked();
		assertThat(orders.countBySaleId(saleId)).isZero();
		assertThat(dbStock(saleId)).isEqualTo(10);
	}
}
