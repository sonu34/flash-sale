package com.flashsale.saleapi.sale;

import com.flashsale.common.redis.RedisKeys;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.server.ResponseStatusException;

import java.time.temporal.ChronoUnit;

@Slf4j
@RequiredArgsConstructor
@Service
public class SaleService {

	private final SaleRepository sales;
	private final InventoryRepository inventory;
	private final StringRedisTemplate redis;

	// TODO(phase 2): cache-aside in Redis (sale:{saleId}, TTL 10 min); available from sale:{saleId}:stock.
	@Transactional(readOnly = true)
	public SaleResponse getSale(long id) {
		// DEBUG, not INFO: this is the hottest read during a sale.
		Sale sale = sales.findById(id).orElseThrow(() -> {
			log.debug("Get sale id={} -> not found", id);
			return new ResponseStatusException(HttpStatus.NOT_FOUND, "Sale " + id + " not found");
		});
		int available = inventory.findById(id).map(Inventory::getAvailable).orElse(0);
		log.debug("Get sale id={} -> found available={}", id, available);
		return SaleResponse.of(sale, available);
	}

	/**
	 * Creates the sale and its inventory row (available = totalStock) in one transaction,
	 * then, once committed, seeds the live Redis stock counter the buy path uses.
	 */
	@Transactional
	public SaleResponse createSale(CreateSaleRequest request) {
		Sale sale = sales.save(Sale.builder()
				.productName(request.productName().strip())
				.price(request.price())
				.totalStock(request.totalStock())
				// DATETIME(6) stores microseconds; truncate so the response matches what is stored.
				.startTime(request.startTime().truncatedTo(ChronoUnit.MICROS))
				.endTime(request.endTime().truncatedTo(ChronoUnit.MICROS))
				.build());
		inventory.save(Inventory.builder().saleId(sale.getId()).available(sale.getTotalStock()).build());
		long saleId = sale.getId();
		int stock = sale.getTotalStock();
		TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
			@Override
			public void afterCommit() {
				redis.opsForValue().set(RedisKeys.saleStock(saleId), Integer.toString(stock));
				log.info("Sale created id={} product=\"{}\" price={} stock={} window={}..{}",
						saleId, sale.getProductName(), sale.getPrice(), stock, sale.getStartTime(), sale.getEndTime());
			}
		});
		return SaleResponse.of(sale, sale.getTotalStock());
	}
}
