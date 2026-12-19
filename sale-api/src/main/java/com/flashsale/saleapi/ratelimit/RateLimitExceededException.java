package com.flashsale.saleapi.ratelimit;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.ErrorResponseException;

/** Rendered by Spring MVC as 429 + Retry-After + application/problem+json. */
public class RateLimitExceededException extends ErrorResponseException {

	private final HttpHeaders headers = new HttpHeaders();

	public RateLimitExceededException(long retryAfterSeconds) {
		super(HttpStatus.TOO_MANY_REQUESTS, problem(retryAfterSeconds), null);
		headers.set(HttpHeaders.RETRY_AFTER, Long.toString(retryAfterSeconds));
	}

	private static ProblemDetail problem(long retryAfterSeconds) {
		ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.TOO_MANY_REQUESTS,
				"Rate limit exceeded. Retry after " + retryAfterSeconds + " second(s).");
		problem.setTitle("Too Many Requests");
		problem.setProperty("retryAfterSeconds", retryAfterSeconds);
		return problem;
	}

	@Override
	public HttpHeaders getHeaders() {
		return headers;
	}
}
