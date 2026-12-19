package com.flashsale.orderworker.service;

import com.flashsale.common.event.OrderCreatedEvent;
import com.flashsale.orderworker.WorkerIntegrationTest;
import com.flashsale.orderworker.domain.Inventory;
import com.flashsale.orderworker.domain.OrderStatus;
import com.flashsale.orderworker.domain.Sale;
import com.flashsale.orderworker.repository.InventoryRepository;
import com.flashsale.orderworker.repository.OrderRepository;
import com.flashsale.orderworker.repository.SaleRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.IntFunction;

import static org.assertj.core.api.Assertions.assertThat;

/** Calls OrderProcessor from many threads at once, as several worker replicas could. */
@WorkerIntegrationTest
class OrderProcessorConcurrencyTest {

	@Autowired OrderProcessor processor;
	@Autowired SaleRepository sales;
	@Autowired InventoryRepository inventory;
	@Autowired OrderRepository orders;
	@Autowired JdbcTemplate jdbc;

	private long sale(int stock) {
		Instant start = Instant.now().truncatedTo(ChronoUnit.MICROS);
		long saleId = sales.save(Sale.builder().productName("Hot item").price(new BigDecimal("1.00"))
				.totalStock(stock).startTime(start).endTime(start.plus(1, ChronoUnit.HOURS)).build()).getId();
		inventory.save(Inventory.builder().saleId(saleId).available(stock).build());
		return saleId;
	}

	private void race(int n, IntFunction<Runnable> task) throws Exception {
		CountDownLatch go = new CountDownLatch(1);
		List<Future<?>> futures = new ArrayList<>();
		try (ExecutorService pool = Executors.newFixedThreadPool(64)) {
			for (int i = 0; i < n; i++) {
				Runnable r = task.apply(i);
				futures.add(pool.submit(() -> {
					go.await();
					r.run();
					return null;
				}));
			}
			go.countDown();
		}
		for (Future<?> f : futures) {
			f.get(); // no exception escaped: duplicates and sold-out are handled, not thrown
		}
	}

	private long count(long saleId, OrderStatus status) {
		return jdbc.queryForObject("SELECT COUNT(*) FROM orders WHERE sale_id = ? AND status = ?",
				Long.class, saleId, status.name());
	}

	@Test
	void moreOrdersThanDbStockNeverOversells() throws Exception {
		long saleId = sale(50);
		long base = 7_000_000 + saleId * 1_000;

		race(200, i -> () -> processor.process(new OrderCreatedEvent(
				Long.toString(base + i), saleId, "user-" + i, "k-" + base + i, Instant.now())));

		assertThat(count(saleId, OrderStatus.PAID)).isEqualTo(50);
		assertThat(count(saleId, OrderStatus.FAILED)).isEqualTo(150);
		assertThat(inventory.findById(saleId).orElseThrow().getAvailable()).isZero();
	}

	@Test
	void sameEventProcessedConcurrentlyCreatesOneOrder() throws Exception {
		long saleId = sale(10);
		OrderCreatedEvent event = new OrderCreatedEvent(
				Long.toString(8_000_000 + saleId), saleId, "racer", "k-race-" + saleId, Instant.now());

		race(20, i -> () -> processor.process(event));

		assertThat(orders.countBySaleId(saleId)).isEqualTo(1);
		assertThat(orders.findById(Long.parseLong(event.orderId())).orElseThrow().getStatus())
				.isEqualTo(OrderStatus.PAID);
		assertThat(inventory.findById(saleId).orElseThrow().getAvailable()).isEqualTo(9);
	}
}
