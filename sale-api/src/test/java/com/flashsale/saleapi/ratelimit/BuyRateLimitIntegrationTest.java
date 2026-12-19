package com.flashsale.saleapi.ratelimit;

import com.flashsale.saleapi.IntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.ResultMatcher;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The interceptor end to end on the real buy endpoint. No stock is seeded, so a
 * request that passes the limiter gets 404 (unknown sale) and one that does not gets 429.
 */
@IntegrationTest
@TestPropertySource(properties = {
		"flashsale.rate-limit.capacity=3",
		"flashsale.rate-limit.refill-tokens-per-second=2", // one token per 500 ms
})
class BuyRateLimitIntegrationTest {

	@Autowired MockMvc mvc;
	@Autowired StringRedisTemplate redis;
	private int keySeq;

	private ResultActions buy(long saleId, String userId) throws Exception {
		return mvc.perform(post("/api/sales/{id}/buy", saleId)
				.header("X-User-Id", userId)
				.header("Idempotency-Key", "k" + keySeq++));
	}

	private static ResultMatcher passedLimiter() {
		return status().isNotFound();
	}

	@BeforeEach
	void flush() {
		redis.getConnectionFactory().getConnection().serverCommands().flushAll();
	}

	@Test
	void allowedUnderLimit() throws Exception {
		for (int i = 0; i < 3; i++) {
			buy(1, "u1")
					.andExpect(passedLimiter());
		}
	}

	@Test
	void blockedOverLimitWith429RetryAfterAndJsonBody() throws Exception {
		for (int i = 0; i < 3; i++) {
			buy(1, "u2").andExpect(passedLimiter());
		}

		buy(1, "u2")
				.andExpect(status().isTooManyRequests())
				.andExpect(header().string("Retry-After", "1"))
				.andExpect(header().string("Content-Type", containsString("application/problem+json")))
				.andExpect(jsonPath("$.status").value(429))
				.andExpect(jsonPath("$.title").value("Too Many Requests"))
				.andExpect(jsonPath("$.retryAfterSeconds").value(1))
				.andExpect(jsonPath("$.detail").value(containsString("Rate limit exceeded")));

		// The limit is per user, not per sale: another sale id shares the bucket...
		buy(2, "u2").andExpect(status().isTooManyRequests());
		// ...while another user is unaffected.
		buy(1, "u3").andExpect(passedLimiter());
	}

	@Test
	void allowedAgainAfterRefill() throws Exception {
		for (int i = 0; i < 3; i++) {
			buy(1, "u4").andExpect(passedLimiter());
		}
		buy(1, "u4").andExpect(status().isTooManyRequests());

		Thread.sleep(700); // > 500 ms per token

		buy(1, "u4").andExpect(passedLimiter());
	}

	@Test
	void missingOrOversizedUserIdIsRejected() throws Exception {
		mvc.perform(post("/api/sales/1/buy"))
				.andExpect(status().isBadRequest())
				.andExpect(header().string("Content-Type", containsString("application/problem+json")))
				.andExpect(jsonPath("$.detail").value(containsString("X-User-Id")));
		mvc.perform(post("/api/sales/1/buy").header("X-User-Id", "   ")).andExpect(status().isBadRequest());
		mvc.perform(post("/api/sales/1/buy").header("X-User-Id", "x".repeat(65))).andExpect(status().isBadRequest());
	}

	@Test
	void otherEndpointsAreNotRateLimited() throws Exception {
		for (int i = 0; i < 10; i++) {
			// No user header and well over capacity, yet never 400/429: only the buy path is guarded.
			mvc.perform(get("/api/sales/999999")).andExpect(status().isNotFound());
		}
	}
}
