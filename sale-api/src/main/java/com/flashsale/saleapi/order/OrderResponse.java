package com.flashsale.saleapi.order;

import java.time.Instant;

public record OrderResponse(long id, String userId, long saleId, String status, Instant createdAt) {

	static OrderResponse of(Order order) {
		return new OrderResponse(order.getId(), order.getUserId(), order.getSaleId(), order.getStatus(),
				order.getCreatedAt());
	}
}
