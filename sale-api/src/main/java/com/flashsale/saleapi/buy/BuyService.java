package com.flashsale.saleapi.buy;

import com.flashsale.common.event.OrderCreatedEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.regex.Pattern;

/**
 * The buy path: Redis reservation → Kafka publish. Deliberately has no database
 * dependency (CLAUDE.md rule 1); order-worker writes the order to MySQL.
 * Rate limiting happens before this, in RateLimitInterceptor.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class BuyService {

	/** Fits orders.idempotency_key VARCHAR(64) and keeps Redis keys clean. */
	private static final Pattern IDEMPOTENCY_KEY = Pattern.compile("[A-Za-z0-9._:-]{1,64}");

	private final StockReservationService reservations;
	private final OrderEventPublisher publisher;

	public BuyResult buy(long saleId, String userId, String idempotencyKey) {
		if (!IDEMPOTENCY_KEY.matcher(idempotencyKey).matches()) {
			throw BuyException.invalidIdempotencyKey();
		}

		Reservation reservation = reservations.reserve(saleId, userId, idempotencyKey);
		// DEBUG, not INFO: one line per buy is too much at flash-sale volume.
		log.debug("Buy saleId={} userId={} key={} -> {} orderId={}",
				saleId, userId, idempotencyKey, reservation.outcome(), reservation.orderId());
		return switch (reservation.outcome()) {
			case RESERVED -> publish(saleId, userId, idempotencyKey, reservation.orderId());
			case DUPLICATE -> new BuyResult(reservation.orderId(), false, reservation.status());
			case KEY_REUSED -> throw BuyException.idempotencyKeyReused();
			case NO_SALE -> throw BuyException.saleNotFound(saleId);
			case ALREADY_BOUGHT -> throw BuyException.alreadyBought(saleId);
			case SOLD_OUT -> throw BuyException.soldOut(saleId);
		};
	}

	private BuyResult publish(long saleId, String userId, String idempotencyKey, long orderId) {
		OrderCreatedEvent event = new OrderCreatedEvent(
				Long.toString(orderId), saleId, userId, idempotencyKey, Instant.now());
		try {
			publisher.publish(event);
			return new BuyResult(orderId, true, "PENDING");
		} catch (OrderEventPublisher.OrderPublishException e) {
			compensate(saleId, userId, idempotencyKey, orderId);
			throw BuyException.publishFailed(e);
		}
	}

	private void compensate(long saleId, String userId, String idempotencyKey, long orderId) {
		try {
			reservations.release(saleId, userId, idempotencyKey, orderId);
			log.warn("Kafka publish failed; released reservation saleId={} orderId={}", saleId, orderId);
		} catch (RuntimeException e) {
			// Stock stays taken (undersell, never oversell) until reconciled.
			log.error("Kafka publish failed AND stock release failed; saleId={} orderId={} userId={}",
					saleId, orderId, userId, e);
		}
	}
}
