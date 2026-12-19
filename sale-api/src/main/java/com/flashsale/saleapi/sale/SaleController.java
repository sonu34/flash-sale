package com.flashsale.saleapi.sale;

import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RequiredArgsConstructor
@RestController
@RequestMapping("/api/sales")
public class SaleController {

	private final SaleService saleService;

	@GetMapping("/{id}")
	public SaleResponse getSale(@PathVariable long id) {
		return saleService.getSale(id);
	}
}
