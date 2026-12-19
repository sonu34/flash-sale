package com.flashsale.saleapi.sale;

import com.flashsale.saleapi.IntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@IntegrationTest
class SaleApiIntegrationTest {

	@Autowired MockMvc mvc;
	@Autowired JdbcTemplate jdbc;

	@BeforeEach
	void cleanDb() {
		jdbc.update("DELETE FROM orders");
		jdbc.update("DELETE FROM inventory");
		jdbc.update("DELETE FROM sales");
	}

	private static String saleJson(String name, String price, int stock, String start, String end) {
		return """
				{"productName":"%s","price":%s,"totalStock":%d,"startTime":"%s","endTime":"%s"}"""
				.formatted(name, price, stock, start, end);
	}

	@Test
	void createSaleThenGetIt() throws Exception {
		String location = mvc.perform(post("/api/admin/sales")
						.contentType(MediaType.APPLICATION_JSON)
						.content(saleJson("Limited Sneakers", "129.99", 500,
								"2026-12-20T10:00:00Z", "2026-12-20T11:00:00.123456789Z")))
				.andExpect(status().isCreated())
				.andExpect(header().string("Location", containsString("/api/sales/")))
				.andExpect(jsonPath("$.productName").value("Limited Sneakers"))
				.andExpect(jsonPath("$.totalStock").value(500))
				.andExpect(jsonPath("$.available").value(500))
				.andReturn().getResponse().getHeader("Location");

		long id = Long.parseLong(location.substring(location.lastIndexOf('/') + 1));

		// Sale and inventory rows were written together.
		assertThat(jdbc.queryForObject("SELECT available FROM inventory WHERE sale_id = ?", Integer.class, id))
				.isEqualTo(500);

		mvc.perform(get(location))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.id").value(id))
				.andExpect(jsonPath("$.productName").value("Limited Sneakers"))
				.andExpect(jsonPath("$.price").value(129.99))
				.andExpect(jsonPath("$.totalStock").value(500))
				.andExpect(jsonPath("$.available").value(500))
				.andExpect(jsonPath("$.startTime").value("2026-12-20T10:00:00Z"))
				// Truncated to the column's microsecond precision.
				.andExpect(jsonPath("$.endTime").value("2026-12-20T11:00:00.123456Z"));
	}

	@Test
	void getSaleReflectsCurrentInventory() throws Exception {
		jdbc.update("""
				INSERT INTO sales (id, product_name, price, total_stock, start_time, end_time)
				VALUES (42, 'Watch', 99.50, 10, '2026-12-20 10:00:00', '2026-12-20 11:00:00')""");
		jdbc.update("INSERT INTO inventory (sale_id, available, version) VALUES (42, 3, 7)");

		mvc.perform(get("/api/sales/42"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.totalStock").value(10))
				.andExpect(jsonPath("$.available").value(3));
	}

	@Test
	void unknownSaleIs404ProblemDetail() throws Exception {
		mvc.perform(get("/api/sales/999999"))
				.andExpect(status().isNotFound())
				.andExpect(header().string("Content-Type", containsString("application/problem+json")))
				.andExpect(jsonPath("$.detail").value("Sale 999999 not found"));
	}

	@Test
	void nonNumericSaleIdIs400() throws Exception {
		mvc.perform(get("/api/sales/abc")).andExpect(status().isBadRequest());
	}

	@Test
	void invalidCreateRequestsAre400AndWriteNothing() throws Exception {
		String[] invalid = {
				saleJson("", "10.00", 5, "2026-12-20T10:00:00Z", "2026-12-20T11:00:00Z"),        // blank name
				saleJson("X", "-1.00", 5, "2026-12-20T10:00:00Z", "2026-12-20T11:00:00Z"),       // negative price
				saleJson("X", "10.001", 5, "2026-12-20T10:00:00Z", "2026-12-20T11:00:00Z"),      // 3 decimals
				saleJson("X", "123456789.00", 5, "2026-12-20T10:00:00Z", "2026-12-20T11:00:00Z"), // > DECIMAL(10,2)
				saleJson("X", "10.00", 0, "2026-12-20T10:00:00Z", "2026-12-20T11:00:00Z"),       // zero stock
				saleJson("X", "10.00", 5, "2026-12-20T11:00:00Z", "2026-12-20T10:00:00Z"),       // end before start
				saleJson("X", "10.00", 5, "2026-12-20T10:00:00Z", "2026-12-20T10:00:00Z"),       // empty window
				"{\"productName\":\"X\"}",                                                         // missing fields
				"not json",
		};
		for (String body : invalid) {
			mvc.perform(post("/api/admin/sales").contentType(MediaType.APPLICATION_JSON).content(body))
					.andExpect(status().isBadRequest());
		}
		assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM sales", Integer.class)).isZero();
	}
}
