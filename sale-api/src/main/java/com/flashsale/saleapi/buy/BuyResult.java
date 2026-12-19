package com.flashsale.saleapi.buy;

/**
 * @param created false when this was a replay of an earlier request with the same Idempotency-Key
 * @param status  PENDING for a new order; for a replay, the latest status order-worker recorded
 */
public record BuyResult(long orderId, boolean created, String status) {
}
