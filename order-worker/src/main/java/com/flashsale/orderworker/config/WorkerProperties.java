package com.flashsale.orderworker.config;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;

/** {@code flashsale.worker.*} */
@Validated
@ConfigurationProperties("flashsale.worker")
public record WorkerProperties(
		@NotBlank String ordersTopic,
		@NotBlank String dltTopic,
		@Valid @NotNull Retry retry,
		@Valid @NotNull Payment payment) {

	/** Exponential backoff between redeliveries of a failed record, before it goes to the DLT. */
	public record Retry(
			@PositiveOrZero int maxRetries,
			@NotNull Duration initialInterval,
			@DecimalMin("1.0") double multiplier,
			@NotNull Duration maxInterval) {
	}

	/** @param failureRate probability (0-1) that MockPaymentService declines a charge */
	public record Payment(@DecimalMin("0.0") @DecimalMax("1.0") double failureRate) {
	}
}
