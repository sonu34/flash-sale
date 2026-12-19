package com.flashsale.saleapi.buy;

import com.flashsale.common.redis.RedisKeys;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Service;

import java.util.List;

/** Redis side of the buy path. Each call is one atomic Lua script. */
@Service
@RequiredArgsConstructor
public class StockReservationService {

	private static final RedisScript<List> RESERVE =
			RedisScript.of(new ClassPathResource("scripts/buy_reserve.lua"), List.class);
	private static final RedisScript<Long> RELEASE =
			RedisScript.of(new ClassPathResource("scripts/buy_release.lua"), Long.class);

	private final StringRedisTemplate redis;
	private final BuyProperties properties;

	public Reservation reserve(long saleId, String userId, String idempotencyKey) {
		@SuppressWarnings("unchecked")
		List<String> reply = redis.execute(RESERVE,
				List.of(RedisKeys.saleStock(saleId), RedisKeys.saleBuyers(saleId),
						RedisKeys.idempotency(idempotencyKey), RedisKeys.ORDER_ID_SEQ),
				userId, Long.toString(saleId), Long.toString(properties.idempotencyTtl().toSeconds()));
		if (reply == null || reply.size() != 3) {
			throw new IllegalStateException("Unexpected buy script reply: " + reply);
		}
		ReservationOutcome outcome = ReservationOutcome.valueOf(reply.get(0));
		Long orderId = reply.get(1).isEmpty() ? null : Long.valueOf(reply.get(1));
		String status = reply.get(2).isEmpty() ? null : reply.get(2);
		return new Reservation(outcome, orderId, status);
	}

	/** Gives the stock back and forgets the reservation. Returns false if there was nothing to release. */
	public boolean release(long saleId, String userId, String idempotencyKey, long orderId) {
		Long released = redis.execute(RELEASE,
				List.of(RedisKeys.saleStock(saleId), RedisKeys.saleBuyers(saleId),
						RedisKeys.idempotency(idempotencyKey)),
				userId, Long.toString(orderId));
		return Long.valueOf(1).equals(released);
	}
}
