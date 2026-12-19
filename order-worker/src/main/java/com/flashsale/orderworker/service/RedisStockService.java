package com.flashsale.orderworker.service;

import com.flashsale.common.redis.RedisKeys;
import com.flashsale.orderworker.domain.OrderStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * The worker's Redis writes: compensating the live stock counter sale-api reserved, and
 * recording an order's final status in its idempotency record for replayed buy requests.
 */
@Service
@RequiredArgsConstructor
public class RedisStockService {

	private static final RedisScript<Long> RESTOCK =
			RedisScript.of(new ClassPathResource("scripts/restock.lua"), Long.class);
	private static final RedisScript<Long> ORDER_STATUS =
			RedisScript.of(new ClassPathResource("scripts/order_status.lua"), Long.class);

	private final StringRedisTemplate redis;

	public void restock(long saleId, String userId) {
		redis.execute(RESTOCK, List.of(RedisKeys.saleStock(saleId), RedisKeys.saleBuyers(saleId)), userId);
	}

	/** Sets {@code status} on {@code idem:{key}} if that record exists and holds this order. */
	public void recordStatus(String idempotencyKey, long orderId, OrderStatus status) {
		redis.execute(ORDER_STATUS, List.of(RedisKeys.idempotency(idempotencyKey)),
				Long.toString(orderId), status.name());
	}
}
