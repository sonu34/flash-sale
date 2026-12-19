package com.flashsale.saleapi.buy;

/**
 * Status is always PENDING here: the order is accepted but not yet persisted.
 * Poll GET /api/orders/{orderId} for its current status.
 */
public record BuyResponse(long orderId, String status) {

	static BuyResponse pending(long orderId) {
		return new BuyResponse(orderId, "PENDING");
	}
}
