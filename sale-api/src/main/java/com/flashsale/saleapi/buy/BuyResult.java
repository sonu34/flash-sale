package com.flashsale.saleapi.buy;

/** @param created false when this was a replay of an earlier request with the same Idempotency-Key */
public record BuyResult(long orderId, boolean created) {
}
