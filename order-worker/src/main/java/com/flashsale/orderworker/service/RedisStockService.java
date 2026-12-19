package com.flashsale.orderworker.service;

import com.flashsale.common.redis.RedisKeys;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Service;

import java.util.List;

/** The worker's only Redis write: compensating the live stock counter sale-api reserved. */
@Service
@RequiredArgsConstructor
public class RedisStockService {

	private static final RedisScript<Long> RESTOCK =
			RedisScript.of(new ClassPathResource("scripts/restock.lua"), Long.class);

	private final StringRedisTemplate redis;

	public void restock(long saleId, String userId) {
		redis.execute(RESTOCK, List.of(RedisKeys.saleStock(saleId), RedisKeys.saleBuyers(saleId)), userId);
	}
}
