package com.flashsale.saleapi.buy;

/** @param orderId set for RESERVED and DUPLICATE, otherwise null */
public record Reservation(ReservationOutcome outcome, Long orderId) {
}
