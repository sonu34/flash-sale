package com.flashsale.orderworker.payment;

public interface PaymentService {

	/**
	 * Charges the buyer for an order. Must be idempotent per {@code orderId}: a
	 * redelivered event can call it again for the same order.
	 *
	 * @return true if the payment succeeded, false if it was declined
	 * @throws RuntimeException on a technical failure (the event is retried)
	 */
	boolean charge(long orderId, String userId, long saleId);
}
