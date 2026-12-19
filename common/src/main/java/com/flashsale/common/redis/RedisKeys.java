package com.flashsale.common.redis;

/** Every Redis key the services use (see the table in CLAUDE.md). Shared so names never drift. */
public final class RedisKeys {

	/** Counter part of order ids, which are allocated on the buy path before the order reaches MySQL. */
	public static final String ORDER_ID_SEQ = "order:id:seq";

	private RedisKeys() {
	}

	public static String saleStock(long saleId) {
		return "sale:" + saleId + ":stock";
	}

	public static String saleBuyers(long saleId) {
		return "sale:" + saleId + ":buyers";
	}

	public static String idempotency(String key) {
		return "idem:" + key;
	}

	public static String userRateLimit(String userId) {
		return "rl:user:" + userId;
	}
}
