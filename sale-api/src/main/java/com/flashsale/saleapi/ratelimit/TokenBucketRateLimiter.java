package com.flashsale.saleapi.ratelimit;

import com.flashsale.common.redis.RedisKeys;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * Per-user token bucket in Redis. The whole check-refill-consume step is one Lua
 * script, so it is atomic across every sale-api instance.
 */
@Service
@RequiredArgsConstructor
public class TokenBucketRateLimiter {

	private static final RedisScript<List> SCRIPT =
			RedisScript.of(new ClassPathResource("scripts/token_bucket.lua"), List.class);

	private final StringRedisTemplate redis;
	private final RateLimitProperties properties;

	/** Takes one token from the user's bucket using the configured capacity and rate. */
	public RateLimitResult tryConsume(String userId) {
		return tryConsume(RedisKeys.userRateLimit(userId), properties.capacity(), properties.refillTokensPerSecond());
	}

	/** Takes one token from the bucket at {@code key}, with explicit limits. */
	public RateLimitResult tryConsume(String key, int capacity, double refillTokensPerSecond) {
		@SuppressWarnings("unchecked")
		List<Long> reply = redis.execute(SCRIPT, List.of(key),
				Integer.toString(capacity), Double.toString(refillTokensPerSecond), "1");
		if (reply == null || reply.size() != 3) {
			throw new IllegalStateException("Unexpected rate limit script reply: " + reply);
		}
		return new RateLimitResult(reply.get(0) == 1L, reply.get(1), reply.get(2));
	}
}
