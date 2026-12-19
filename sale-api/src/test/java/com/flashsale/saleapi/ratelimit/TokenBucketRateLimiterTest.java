package com.flashsale.saleapi.ratelimit;

import com.flashsale.saleapi.IntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;

/** Runs the Lua script against a real Redis 7. */
@IntegrationTest
class TokenBucketRateLimiterTest {

	/** So slow that no measurable refill happens during a test. */
	private static final double NO_REFILL = 0.001;

	@Autowired TokenBucketRateLimiter limiter;
	@Autowired StringRedisTemplate redis;

	@BeforeEach
	void flush() {
		redis.getConnectionFactory().getConnection().serverCommands().flushAll();
	}

	@Test
	void allowsRequestsUpToCapacity() {
		for (int i = 1; i <= 5; i++) {
			RateLimitResult result = limiter.tryConsume("rl:user:alice", 5, NO_REFILL);
			assertThat(result.allowed()).isTrue();
			assertThat(result.remainingTokens()).isEqualTo(5 - i);
			assertThat(result.retryAfterMillis()).isZero();
		}
	}

	@Test
	void blocksOnceCapacityIsSpent() {
		for (int i = 0; i < 3; i++) {
			assertThat(limiter.tryConsume("rl:user:bob", 3, 0.5).allowed()).isTrue();
		}

		RateLimitResult blocked = limiter.tryConsume("rl:user:bob", 3, 0.5);
		assertThat(blocked.allowed()).isFalse();
		assertThat(blocked.remainingTokens()).isZero();
		// At 0.5 tokens/s the next token is ~2s away.
		assertThat(blocked.retryAfterMillis()).isBetween(1500L, 2000L);
		assertThat(blocked.retryAfterSeconds()).isEqualTo(2);
	}

	@Test
	void rejectedRequestsDoNotSpendTokens() {
		assertThat(limiter.tryConsume("rl:user:carol", 1, 0.5).allowed()).isTrue();
		for (int i = 0; i < 10; i++) {
			assertThat(limiter.tryConsume("rl:user:carol", 1, 0.5).allowed()).isFalse();
		}
		// Hammering while blocked must not push the next token further away.
		assertThat(limiter.tryConsume("rl:user:carol", 1, 0.5).retryAfterMillis()).isLessThanOrEqualTo(2000L);
	}

	@Test
	void refillsAfterTimePasses() throws InterruptedException {
		// 4 tokens/s = one token every 250 ms.
		assertThat(limiter.tryConsume("rl:user:dave", 2, 4).allowed()).isTrue();
		assertThat(limiter.tryConsume("rl:user:dave", 2, 4).allowed()).isTrue();
		assertThat(limiter.tryConsume("rl:user:dave", 2, 4).allowed()).isFalse();

		Thread.sleep(700); // refills ~2.8 tokens, capped at capacity 2

		assertThat(limiter.tryConsume("rl:user:dave", 2, 4).allowed()).isTrue();
		assertThat(limiter.tryConsume("rl:user:dave", 2, 4).allowed()).isTrue();
		assertThat(limiter.tryConsume("rl:user:dave", 2, 4).allowed()).isFalse();
	}

	@Test
	void refillNeverExceedsCapacity() throws InterruptedException {
		assertThat(limiter.tryConsume("rl:user:erin", 2, 100).allowed()).isTrue();
		Thread.sleep(200); // would be 20 tokens without the cap

		assertThat(limiter.tryConsume("rl:user:erin", 2, 100).remainingTokens()).isEqualTo(1);
	}

	@Test
	void usersHaveIndependentBuckets() {
		assertThat(limiter.tryConsume("rl:user:frank", 1, NO_REFILL).allowed()).isTrue();
		assertThat(limiter.tryConsume("rl:user:frank", 1, NO_REFILL).allowed()).isFalse();
		assertThat(limiter.tryConsume("rl:user:grace", 1, NO_REFILL).allowed()).isTrue();
	}

	@Test
	void storesBucketAsHashWithExpiry() {
		limiter.tryConsume("rl:user:heidi", 5, 1);

		assertThat(redis.opsForHash().keys("rl:user:heidi")).containsExactlyInAnyOrder("tokens", "last_refill");
		// Expires once it would have refilled anyway: (5 - 4) / 1 s + 1 s slack.
		assertThat(redis.getExpire("rl:user:heidi")).isBetween(1L, 2L);
	}

	@Test
	void usesConfiguredLimitsForUserIds() {
		// application.yml: capacity 5.
		for (int i = 0; i < 5; i++) {
			assertThat(limiter.tryConsume("ivan").allowed()).isTrue();
		}
		assertThat(limiter.tryConsume("ivan").allowed()).isFalse();
		assertThat(redis.hasKey("rl:user:ivan")).isTrue();
	}

	@Test
	void concurrentRequestsNeverOverspendTheBucket() throws Exception {
		int capacity = 50;
		int requests = 1000;
		CountDownLatch go = new CountDownLatch(1);
		List<Future<Boolean>> results = new ArrayList<>();
		try (ExecutorService pool = Executors.newFixedThreadPool(100)) {
			for (int i = 0; i < requests; i++) {
				results.add(pool.submit(() -> {
					go.await();
					return limiter.tryConsume("rl:user:mallory", capacity, NO_REFILL).allowed();
				}));
			}
			go.countDown();
		}

		long allowed = 0;
		for (Future<Boolean> r : results) {
			if (r.get()) allowed++;
		}
		assertThat(allowed).isEqualTo(capacity);
	}
}
