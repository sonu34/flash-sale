package com.flashsale.saleapi.buy;

/** Outcomes of buy_reserve.lua, by name. */
public enum ReservationOutcome {
	/** Stock taken and order id allocated. */
	RESERVED,
	/** Same Idempotency-Key, same user and sale: the earlier order id is returned. */
	DUPLICATE,
	/** Same Idempotency-Key used for a different user or sale. */
	KEY_REUSED,
	/** No stock counter in Redis: unknown sale (or stock not seeded). */
	NO_SALE,
	ALREADY_BOUGHT,
	SOLD_OUT
}
