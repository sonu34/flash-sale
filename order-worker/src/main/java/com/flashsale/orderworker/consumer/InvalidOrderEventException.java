package com.flashsale.orderworker.consumer;

/** The event can never be processed as sent; it goes to the DLT without retries. */
public class InvalidOrderEventException extends RuntimeException {

	public InvalidOrderEventException(String message) {
		super(message);
	}
}
