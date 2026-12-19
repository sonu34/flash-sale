package com.flashsale.saleapi.buy;

import com.flashsale.saleapi.RequestHeaders;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;

@RestController
@RequiredArgsConstructor
public class BuyController {

	private final BuyService buyService;

	/**
	 * 202 for a new order, 200 for a replay of the same Idempotency-Key (same order id,
	 * latest status).
	 * Rejections are problem+json: 409 sold out / already bought, 404 unknown sale,
	 * 422 key reused, 429 rate limited, 503 could not be placed.
	 */
	@PostMapping("/api/sales/{saleId}/buy")
	public ResponseEntity<BuyResponse> buy(@PathVariable long saleId,
			@RequestHeader(RequestHeaders.USER_ID) String userId,
			@RequestHeader(RequestHeaders.IDEMPOTENCY_KEY) String idempotencyKey) {
		BuyResult result = buyService.buy(saleId, userId, idempotencyKey);
		return ResponseEntity.status(result.created() ? HttpStatus.ACCEPTED : HttpStatus.OK)
				.location(URI.create("/api/orders/" + result.orderId()))
				.body(BuyResponse.of(result));
	}
}
