package com.flashsale.orderworker.repository;

import com.flashsale.orderworker.WorkerIntegrationTest;
import com.flashsale.orderworker.domain.Inventory;
import com.flashsale.orderworker.domain.Sale;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;

@WorkerIntegrationTest
class InventoryConcurrencyTest {

	private static final int STOCK = 100;
	private static final int BUYERS = 1000;

	@Autowired SaleRepository sales;
	@Autowired InventoryRepository inventory;

	@Test
	void thousandConcurrentBuyersNeverOversell() throws Exception {
		Instant start = Instant.now();
		long saleId = sales.save(Sale.builder()
				.productName("Console")
				.price(new BigDecimal("399.00"))
				.totalStock(STOCK)
				.startTime(start)
				.endTime(start.plus(1, ChronoUnit.HOURS))
				.build()).getId();
		inventory.save(Inventory.builder().saleId(saleId).available(STOCK).build());

		CountDownLatch go = new CountDownLatch(1);
		List<Future<Integer>> results = new ArrayList<>();
		try (ExecutorService pool = Executors.newFixedThreadPool(BUYERS)) {
			for (int i = 0; i < BUYERS; i++) {
				results.add(pool.submit(() -> {
					go.await();
					return inventory.decrementAvailable(saleId);
				}));
			}
			go.countDown();
		}

		int sold = 0;
		for (Future<Integer> r : results) {
			sold += r.get();
		}
		assertThat(sold).isEqualTo(STOCK);
		assertThat(inventory.findById(saleId).orElseThrow().getAvailable()).isZero();
	}
}
