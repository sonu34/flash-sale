package com.flashsale.saleapi.buy;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;

/**
 * Buy path settings ({@code flashsale.buy.*}).
 *
 * @param ordersTopic       Kafka topic for {@code OrderCreatedEvent}
 * @param idempotencyTtl    how long a buy can be replayed with the same Idempotency-Key
 * @param publishTimeout    max wait for the Kafka ack before giving the stock back
 */
@Validated
@ConfigurationProperties("flashsale.buy")
public record BuyProperties(
		@NotBlank String ordersTopic,
		@NotNull Duration idempotencyTtl,
		@NotNull Duration publishTimeout) {
}
