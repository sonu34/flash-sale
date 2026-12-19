package com.flashsale.saleapi.sale;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;

public record CreateSaleRequest(
		@NotBlank @Size(max = 255) String productName,
		@NotNull @DecimalMin("0.00") @Digits(integer = 8, fraction = 2) BigDecimal price,
		@NotNull @Positive Integer totalStock,
		@NotNull Instant startTime,
		@NotNull Instant endTime) {

	@JsonIgnore
	@AssertTrue(message = "endTime must be after startTime")
	public boolean isTimeWindowValid() {
		return startTime == null || endTime == null || endTime.isAfter(startTime);
	}
}
