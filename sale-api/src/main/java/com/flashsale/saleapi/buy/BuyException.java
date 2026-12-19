package com.flashsale.saleapi.buy;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.ErrorResponseException;

/** A rejected buy, rendered as problem+json with a machine-readable {@code code}. */
public class BuyException extends ErrorResponseException {

	private final HttpHeaders headers = new HttpHeaders();

	private BuyException(HttpStatus status, String code, String detail, Throwable cause) {
		super(status, problem(status, code, detail), cause);
	}

	private static ProblemDetail problem(HttpStatus status, String code, String detail) {
		ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
		problem.setProperty("code", code);
		return problem;
	}

	public static BuyException soldOut(long saleId) {
		return new BuyException(HttpStatus.CONFLICT, "SOLD_OUT", "Sale " + saleId + " is sold out.", null);
	}

	public static BuyException alreadyBought(long saleId) {
		return new BuyException(HttpStatus.CONFLICT, "ALREADY_PURCHASED",
				"You have already bought from sale " + saleId + ".", null);
	}

	public static BuyException saleNotFound(long saleId) {
		return new BuyException(HttpStatus.NOT_FOUND, "SALE_NOT_FOUND",
				"Sale " + saleId + " not found or not open for buying.", null);
	}

	public static BuyException idempotencyKeyReused() {
		return new BuyException(HttpStatus.UNPROCESSABLE_ENTITY, "IDEMPOTENCY_KEY_REUSED",
				"This Idempotency-Key was already used for a different request.", null);
	}

	public static BuyException invalidIdempotencyKey() {
		return new BuyException(HttpStatus.BAD_REQUEST, "INVALID_IDEMPOTENCY_KEY",
				"Idempotency-Key must be 1-64 characters of [A-Za-z0-9._:-].", null);
	}

	public static BuyException publishFailed(Throwable cause) {
		BuyException e = new BuyException(HttpStatus.SERVICE_UNAVAILABLE, "ORDER_NOT_PLACED",
				"The order could not be placed. Nothing was reserved; please retry.", cause);
		e.headers.set(HttpHeaders.RETRY_AFTER, "1");
		return e;
	}

	@Override
	public HttpHeaders getHeaders() {
		return headers;
	}
}
