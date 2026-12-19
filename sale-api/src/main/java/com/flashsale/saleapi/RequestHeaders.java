package com.flashsale.saleapi;

public final class RequestHeaders {

	/** Identifies the buyer. TODO: derive from an authenticated principal, not a client header. */
	public static final String USER_ID = "X-User-Id";
	public static final String IDEMPOTENCY_KEY = "Idempotency-Key";

	/** Matches orders.user_id VARCHAR(64); also bounds Redis key sizes. */
	public static final int MAX_USER_ID_LENGTH = 64;

	private RequestHeaders() {
	}
}
