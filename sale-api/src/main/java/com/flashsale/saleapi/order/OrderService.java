package com.flashsale.saleapi.order;

import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@RequiredArgsConstructor
@Service
public class OrderService {

	private final OrderRepository orders;

	@Transactional(readOnly = true)
	public OrderResponse getOrder(long id) {
		return orders.findById(id)
				.map(OrderResponse::of)
				.orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Order " + id + " not found"));
	}
}
