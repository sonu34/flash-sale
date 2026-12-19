package com.flashsale.saleapi.order;

import com.flashsale.saleapi.IntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@IntegrationTest
class OrderApiIntegrationTest {

	@Autowired MockMvc mvc;
	@Autowired JdbcTemplate jdbc;

	@BeforeEach
	void seed() {
		jdbc.update("DELETE FROM orders");
		jdbc.update("DELETE FROM inventory");
		jdbc.update("DELETE FROM sales");
		jdbc.update("""
				INSERT INTO sales (id, product_name, price, total_stock, start_time, end_time)
				VALUES (7, 'Phone', 499.99, 100, '2026-12-20 10:00:00', '2026-12-20 11:00:00')""");
		// Orders are written by order-worker; simulate one here.
		jdbc.update("""
				INSERT INTO orders (id, idempotency_key, user_id, sale_id, status, created_at)
				VALUES (1001, 'idem-abc', 'user-42', 7, 'PENDING', '2026-12-20 10:00:01.250000')""");
	}

	@Test
	void getExistingOrder() throws Exception {
		mvc.perform(get("/api/orders/1001"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.id").value(1001))
				.andExpect(jsonPath("$.userId").value("user-42"))
				.andExpect(jsonPath("$.saleId").value(7))
				.andExpect(jsonPath("$.status").value("PENDING"))
				.andExpect(jsonPath("$.createdAt").value("2026-12-20T10:00:01.250Z"))
				// The idempotency key is an internal detail and is not exposed.
				.andExpect(jsonPath("$.idempotencyKey").doesNotExist());
	}

	@Test
	void unknownOrderIs404ProblemDetail() throws Exception {
		mvc.perform(get("/api/orders/5"))
				.andExpect(status().isNotFound())
				.andExpect(header().string("Content-Type", containsString("application/problem+json")))
				.andExpect(jsonPath("$.detail").value("Order 5 not found"));
	}
}
