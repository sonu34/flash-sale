package com.flashsale.saleapi.ratelimit;

import com.flashsale.saleapi.RequestHeaders;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.stereotype.Component;
import org.springframework.web.ErrorResponseException;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * Per-user rate limit for the buy endpoint. Exceptions thrown here go through
 * Spring MVC's exception handling, so rejections are rendered as problem+json.
 */
@Component
@RequiredArgsConstructor
public class RateLimitInterceptor implements HandlerInterceptor {

	private final TokenBucketRateLimiter rateLimiter;

	@Override
	public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
		String userId = request.getHeader(RequestHeaders.USER_ID);
		if (userId == null || userId.isBlank() || userId.length() > RequestHeaders.MAX_USER_ID_LENGTH) {
			// No user, no bucket: never let an unidentified request skip the limit.
			throw new ErrorResponseException(HttpStatus.BAD_REQUEST,
					ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST,
							"Header " + RequestHeaders.USER_ID + " is required (1-" + RequestHeaders.MAX_USER_ID_LENGTH
									+ " characters)."),
					null);
		}
		RateLimitResult result = rateLimiter.tryConsume(userId);
		if (!result.allowed()) {
			throw new RateLimitExceededException(result.retryAfterSeconds());
		}
		return true;
	}
}
