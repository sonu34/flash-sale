package com.flashsale.saleapi.buy;

/**
 * @param orderId set for RESERVED and DUPLICATE, otherwise null
 * @param status  order status as recorded in Redis (PENDING, PAID, FAILED) for RESERVED
 *                and DUPLICATE, otherwise null
 */
public record Reservation(ReservationOutcome outcome, Long orderId, String status) {
}
