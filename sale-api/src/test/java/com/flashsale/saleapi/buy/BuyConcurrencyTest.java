package com.flashsale.saleapi.buy;

import com.flashsale.saleapi.IntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.IntFunction;

import static org.assertj.core.api.Assertions.assertThat;

/** Calls BuyService directly (no per-user rate limit) to hammer the Redis script. */
@IntegrationTest
class BuyConcurrencyTest {

	@Autowired BuyService buyService;
	@Autowired StringRedisTemplate redis;

	@BeforeEach
	void flush() {
		redis.getConnectionFactory().getConnection().serverCommands().flushAll();
	}

	/** Runs {@code n} tasks released at the same instant; returns each outcome (result or exception). */
	private List<Object> race(int n, IntFunction<Callable<Object>> task) throws Exception {
		CountDownLatch go = new CountDownLatch(1);
		List<Future<Object>> futures = new ArrayList<>();
		try (ExecutorService pool = Executors.newFixedThreadPool(200)) {
			for (int i = 0; i < n; i++) {
				Callable<Object> c = task.apply(i);
				futures.add(pool.submit(() -> {
					go.await();
					try {
						return c.call();
					} catch (BuyException e) {
						return e.getBody().getProperties().get("code");
					}
				}));
			}
			go.countDown();
		}
		List<Object> results = new ArrayList<>();
		for (Future<Object> f : futures) {
			results.add(f.get());
		}
		return results;
	}

	@Test
	void thousandBuyersHundredStockExactlyHundredOrders() throws Exception {
		redis.opsForValue().set("sale:20:stock", "100");

		List<Object> results = race(1000, i -> () -> buyService.buy(20, "user-" + i, "key-" + i));

		List<BuyResult> accepted = results.stream().filter(BuyResult.class::isInstance).map(BuyResult.class::cast).toList();
		assertThat(accepted).hasSize(100);
		assertThat(results.stream().filter("SOLD_OUT"::equals)).hasSize(900);
		assertThat(accepted.stream().map(BuyResult::orderId).distinct()).hasSize(100); // unique order ids
		assertThat(redis.opsForValue().get("sale:20:stock")).isEqualTo("0");
		assertThat(redis.opsForSet().size("sale:20:buyers")).isEqualTo(100);

		Set<String> orderIds = new HashSet<>();
		accepted.forEach(r -> orderIds.add(Long.toString(r.orderId())));
		assertThat(OrderEventsProbe.read(e -> e.saleId() == 20, 100, Duration.ofSeconds(15)))
				.hasSize(100)
				.allSatisfy(r -> assertThat(orderIds).contains(r.value().orderId()));
	}

	@Test
	void oneUserManyKeysConcurrentlyGetsExactlyOneOrder() throws Exception {
		redis.opsForValue().set("sale:21:stock", "100");

		List<Object> results = race(200, i -> () -> buyService.buy(21, "greedy", "greedy-" + i));

		assertThat(results.stream().filter(BuyResult.class::isInstance)).hasSize(1);
		assertThat(results.stream().filter("ALREADY_PURCHASED"::equals)).hasSize(199);
		assertThat(redis.opsForValue().get("sale:21:stock")).isEqualTo("99");
	}

	@Test
	void sameIdempotencyKeyConcurrentlyCreatesOneOrder() throws Exception {
		redis.opsForValue().set("sale:22:stock", "100");

		List<Object> results = race(200, i -> () -> buyService.buy(22, "retrier", "same-key"));

		List<BuyResult> ok = results.stream().map(BuyResult.class::cast).toList();
		assertThat(ok.stream().filter(BuyResult::created)).hasSize(1);
		assertThat(ok.stream().map(BuyResult::orderId).distinct()).hasSize(1);
		assertThat(redis.opsForValue().get("sale:22:stock")).isEqualTo("99");
	}
}
