package com.flashsale.saleapi.buy;

/**
 * PENDING for a new order. A replay (same Idempotency-Key) returns the latest status
 * order-worker recorded in Redis: PENDING, PAID or FAILED. GET /api/orders/{orderId}
 * is the source of truth.
 */
public record BuyResponse(long orderId, String status) {

	static BuyResponse of(BuyResult result) {
		return new BuyResponse(result.orderId(), result.status());
	}
}
