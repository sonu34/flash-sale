package com.flashsale.saleapi.buy;

import com.flashsale.common.event.OrderCreatedEvent;
import com.flashsale.saleapi.IntegrationTest;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** POST /api/sales/{saleId}/buy end to end: HTTP → Redis → Kafka. */
@IntegrationTest
class BuyIntegrationTest {

	@Autowired MockMvc mvc;
	@Autowired StringRedisTemplate redis;
	@Autowired JdbcTemplate jdbc;

	@BeforeEach
	void reset() {
		redis.getConnectionFactory().getConnection().serverCommands().flushAll();
		jdbc.update("DELETE FROM orders");
		jdbc.update("DELETE FROM inventory");
		jdbc.update("DELETE FROM sales");
	}

	private void seedStock(long saleId, int stock) {
		redis.opsForValue().set("sale:" + saleId + ":stock", Integer.toString(stock));
	}

	private ResultActions buy(long saleId, String userId, String idempotencyKey) throws Exception {
		return mvc.perform(post("/api/sales/{id}/buy", saleId)
				.header("X-User-Id", userId)
				.header("Idempotency-Key", idempotencyKey));
	}

	private int stock(long saleId) {
		return Integer.parseInt(redis.opsForValue().get("sale:" + saleId + ":stock"));
	}

	@Test
	void acceptsBuyPublishesEventAndReturns202() throws Exception {
		// The sale exists only in Redis: the buy path must not need MySQL.
		seedStock(10, 5);

		String body = buy(10, "alice", "key-alice-1")
				.andExpect(status().isAccepted())
				.andExpect(jsonPath("$.orderId").isNumber())
				.andExpect(jsonPath("$.status").value("PENDING"))
				.andExpect(header().string("Location", containsString("/api/orders/")))
				.andReturn().getResponse().getContentAsString();
		long orderId = Long.parseLong(body.replaceAll(".*\"orderId\":(\\d+).*", "$1"));

		assertThat(stock(10)).isEqualTo(4);
		assertThat(redis.opsForSet().isMember("sale:10:buyers", "alice")).isTrue();
		assertThat(redis.opsForHash().entries("idem:key-alice-1"))
				.containsEntry("order_id", Long.toString(orderId))
				.containsEntry("user_id", "alice")
				.containsEntry("sale_id", "10")
				.containsEntry("status", "PENDING");
		assertThat(redis.getExpire("idem:key-alice-1")).isBetween(86_000L, 86_400L);

		List<ConsumerRecord<String, OrderCreatedEvent>> records = OrderEventsProbe.read(
				e -> e.idempotencyKey().equals("key-alice-1"), 1, Duration.ofSeconds(10));
		assertThat(records).hasSize(1);
		ConsumerRecord<String, OrderCreatedEvent> record = records.getFirst();
		assertThat(record.key()).isEqualTo("10"); // key = saleId
		assertThat(record.value().orderId()).isEqualTo(Long.toString(orderId));
		assertThat(record.value().saleId()).isEqualTo(10);
		assertThat(record.value().userId()).isEqualTo("alice");
		assertThat(record.value().idempotencyKey()).isEqualTo("key-alice-1");
		assertThat(record.value().createdAt()).isNotNull();

		// Nothing was written to MySQL on the buy path.
		assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM orders", Integer.class)).isZero();
	}

	@Test
	void repeatedIdempotencyKeyReturns200WithSameOrderAndNoSecondEvent() throws Exception {
		seedStock(11, 5);
		String first = buy(11, "bob", "key-bob").andExpect(status().isAccepted())
				.andReturn().getResponse().getContentAsString();

		String second = buy(11, "bob", "key-bob")
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("PENDING"))
				.andReturn().getResponse().getContentAsString();

		assertThat(second).isEqualTo(first);
		assertThat(stock(11)).isEqualTo(4); // stock taken once
		assertThat(OrderEventsProbe.read(e -> e.idempotencyKey().equals("key-bob"), 2, Duration.ofSeconds(3)))
				.hasSize(1);
	}

	@Test
	void replayReturnsLatestStatusRecordedByWorker() throws Exception {
		seedStock(17, 5);
		String first = buy(17, "mia", "key-mia").andExpect(status().isAccepted())
				.andExpect(jsonPath("$.status").value("PENDING"))
				.andReturn().getResponse().getContentAsString();
		long orderId = Long.parseLong(first.replaceAll(".*\"orderId\":(\\d+).*", "$1"));

		// What order-worker's order_status.lua does once the order is settled.
		redis.opsForHash().put("idem:key-mia", "status", "PAID");
		buy(17, "mia", "key-mia").andExpect(status().isOk())
				.andExpect(jsonPath("$.orderId").value(orderId))
				.andExpect(jsonPath("$.status").value("PAID"));

		redis.opsForHash().put("idem:key-mia", "status", "FAILED");
		buy(17, "mia", "key-mia").andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("FAILED"));

		// A record written before the status field existed still replays, as PENDING.
		redis.opsForHash().delete("idem:key-mia", "status");
		buy(17, "mia", "key-mia").andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("PENDING"));
		assertThat(stock(17)).isEqualTo(4);
	}

	@Test
	void orderIdsSurviveARedisCounterReset() throws Exception {
		seedStock(17, 5);
		String first = buy(17, "olga", "key-olga").andReturn().getResponse().getContentAsString();
		redis.delete("order:id:seq"); // simulate Redis losing the counter
		Thread.sleep(1100);           // ids from a later second
		String second = buy(17, "pete", "key-pete").andReturn().getResponse().getContentAsString();

		long a = Long.parseLong(first.replaceAll(".*\"orderId\":(\\d+).*", "$1"));
		long b = Long.parseLong(second.replaceAll(".*\"orderId\":(\\d+).*", "$1"));
		assertThat(b).isGreaterThan(a);
		assertThat(b).isLessThan(1L << 53); // exact in JavaScript
	}

	@Test
	void secondPurchaseBySameUserIs409AlreadyBought() throws Exception {
		seedStock(12, 5);
		buy(12, "carol", "key-carol-1").andExpect(status().isAccepted());

		buy(12, "carol", "key-carol-2")
				.andExpect(status().isConflict())
				.andExpect(header().string("Content-Type", containsString("application/problem+json")))
				.andExpect(jsonPath("$.code").value("ALREADY_PURCHASED"));
		assertThat(stock(12)).isEqualTo(4);
	}

	@Test
	void soldOutIs409() throws Exception {
		seedStock(13, 1);
		buy(13, "dave", "key-dave").andExpect(status().isAccepted());

		buy(13, "erin", "key-erin")
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("SOLD_OUT"));
		assertThat(stock(13)).isZero();
		assertThat(redis.hasKey("idem:key-erin")).isFalse(); // a rejection reserves nothing
	}

	@Test
	void unknownSaleIs404() throws Exception {
		buy(999, "frank", "key-frank")
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.code").value("SALE_NOT_FOUND"));
	}

	@Test
	void idempotencyKeyReusedForAnotherRequestIs422() throws Exception {
		seedStock(14, 5);
		seedStock(15, 5);
		buy(14, "grace", "shared-key").andExpect(status().isAccepted());

		buy(14, "heidi", "shared-key") // other user
				.andExpect(status().isUnprocessableEntity())
				.andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_REUSED"));
		buy(15, "grace", "shared-key") // other sale
				.andExpect(status().isUnprocessableEntity());
		assertThat(stock(14)).isEqualTo(4);
		assertThat(stock(15)).isEqualTo(5);
	}

	@Test
	void missingOrInvalidHeadersAre400() throws Exception {
		seedStock(16, 5);
		mvc.perform(post("/api/sales/16/buy").header("X-User-Id", "ivan"))
				.andExpect(status().isBadRequest()); // no Idempotency-Key
		mvc.perform(post("/api/sales/16/buy").header("Idempotency-Key", "k1"))
				.andExpect(status().isBadRequest()); // no X-User-Id
		buy(16, "ivan", "has spaces").andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("INVALID_IDEMPOTENCY_KEY"));
		buy(16, "ivan", "k".repeat(65)).andExpect(status().isBadRequest());
		assertThat(stock(16)).isEqualTo(5);
	}

	@Test
	void adminCreatedSaleIsBuyable() throws Exception {
		String location = mvc.perform(post("/api/admin/sales")
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{"productName":"Drop","price":10.00,"totalStock":2,
								 "startTime":"2026-12-20T10:00:00Z","endTime":"2026-12-20T11:00:00Z"}"""))
				.andExpect(status().isCreated())
				.andReturn().getResponse().getHeader("Location");
		long saleId = Long.parseLong(location.substring(location.lastIndexOf('/') + 1));

		assertThat(stock(saleId)).isEqualTo(2); // seeded after commit
		buy(saleId, "judy", "key-judy").andExpect(status().isAccepted());
		buy(saleId, "kim", "key-kim").andExpect(status().isAccepted());
		buy(saleId, "leo", "key-leo").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("SOLD_OUT"));
	}
}
