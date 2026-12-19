package com.flashsale.orderworker;

import com.flashsale.orderworker.payment.PaymentService;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Deterministic payments for tests, chosen by user id: "decline-*" is declined,
 * "explode-*" throws (a technical failure, so the record is retried), anything
 * else is approved. Counts calls per order.
 */
public class ScriptedPaymentService implements PaymentService {

	private final Map<Long, AtomicInteger> calls = new ConcurrentHashMap<>();

	@Override
	public boolean charge(long orderId, String userId, long saleId) {
		calls.computeIfAbsent(orderId, id -> new AtomicInteger()).incrementAndGet();
		if (userId.startsWith("explode")) {
			throw new IllegalStateException("payment provider unavailable");
		}
		return !userId.startsWith("decline");
	}

	public int calls(long orderId) {
		AtomicInteger n = calls.get(orderId);
		return n == null ? 0 : n.get();
	}
}
