package com.flashsale.orderworker.payment;

import com.flashsale.orderworker.config.WorkerProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.SplittableRandom;

/**
 * Stand-in payment provider: declines {@code flashsale.worker.payment.failure-rate}
 * of orders at random. The outcome is derived from the order id, so it is random
 * across orders but always the same for one order, like a real provider that
 * de-duplicates charges by an idempotency key (a redelivered event must not turn
 * an approved order into a declined one).
 */
@Slf4j
@Service
public class MockPaymentService implements PaymentService {

	private final double failureRate;

	@Autowired
	public MockPaymentService(WorkerProperties properties) {
		this(properties.payment().failureRate());
	}

	MockPaymentService(double failureRate) {
		this.failureRate = failureRate;
	}

	@Override
	public boolean charge(long orderId, String userId, long saleId) {
		boolean approved = new SplittableRandom(orderId).nextDouble() >= failureRate;
		log.info("Mock payment {} for orderId={} userId={}", approved ? "approved" : "DECLINED", orderId, userId);
		return approved;
	}
}
