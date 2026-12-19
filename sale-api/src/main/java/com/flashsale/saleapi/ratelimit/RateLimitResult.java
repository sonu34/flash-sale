package com.flashsale.saleapi.ratelimit;

/**
 * @param remainingTokens  whole tokens left after this request
 * @param retryAfterMillis how long until a token is available; 0 when allowed
 */
public record RateLimitResult(boolean allowed, long remainingTokens, long retryAfterMillis) {

	/** Retry-After value in whole seconds, rounded up and never 0 for a rejection. */
	public long retryAfterSeconds() {
		return Math.max(1, (retryAfterMillis + 999) / 1000);
	}
}
