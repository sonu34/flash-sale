package com.flashsale.common.event;

import java.time.Instant;

/**
 * Published by sale-api after a successful Redis stock reservation;
 * consumed by order-worker, which persists the order.
 */
public record OrderCreatedEvent(
		String orderId,
		long saleId,
		String userId,
		String idempotencyKey,
		Instant createdAt) {
}
