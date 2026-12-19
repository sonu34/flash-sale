package com.flashsale.saleapi.ratelimit;

import jakarta.validation.constraints.Positive;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Per-user token bucket settings ({@code flashsale.rate-limit.*}).
 *
 * @param capacity               burst size: max requests a user can make at once
 * @param refillTokensPerSecond  sustained rate; may be fractional (0.5 = one request every 2s)
 */
@Validated
@ConfigurationProperties("flashsale.rate-limit")
public record RateLimitProperties(
		@Positive int capacity,
		@Positive double refillTokensPerSecond) {
}
