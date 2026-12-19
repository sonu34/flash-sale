package com.flashsale.saleapi.sale;

import java.math.BigDecimal;
import java.time.Instant;

public record SaleResponse(
		long id,
		String productName,
		BigDecimal price,
		int totalStock,
		int available,
		Instant startTime,
		Instant endTime) {

	static SaleResponse of(Sale sale, int available) {
		return new SaleResponse(sale.getId(), sale.getProductName(), sale.getPrice(), sale.getTotalStock(),
				available, sale.getStartTime(), sale.getEndTime());
	}
}
