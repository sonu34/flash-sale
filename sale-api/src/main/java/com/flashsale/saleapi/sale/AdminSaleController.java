package com.flashsale.saleapi.sale;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;

// NOTE: not authenticated yet. Must be protected (auth, or blocked at Nginx) before going public.
@RequiredArgsConstructor
@RestController
@RequestMapping("/api/admin/sales")
public class AdminSaleController {

	private final SaleService saleService;

	@PostMapping
	public ResponseEntity<SaleResponse> createSale(@Valid @RequestBody CreateSaleRequest request) {
		SaleResponse created = saleService.createSale(request);
		return ResponseEntity.created(URI.create("/api/sales/" + created.id())).body(created);
	}
}
