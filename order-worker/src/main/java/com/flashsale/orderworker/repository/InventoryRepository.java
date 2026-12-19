package com.flashsale.orderworker.repository;

import com.flashsale.orderworker.domain.Inventory;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

public interface InventoryRepository extends JpaRepository<Inventory, Long> {

	/**
	 * Atomically takes one unit of stock. The row lock taken by the UPDATE
	 * serialises concurrent callers, and {@code available > 0} stops at zero.
	 *
	 * @return 1 if a unit was taken, 0 if the sale is sold out (or unknown)
	 */
	@Transactional
	@Modifying(clearAutomatically = true, flushAutomatically = true)
	@Query("""
			update Inventory i
			   set i.available = i.available - 1, i.version = i.version + 1
			 where i.saleId = :saleId and i.available > 0""")
	int decrementAvailable(@Param("saleId") long saleId);

	/** Gives one unit of stock back, for compensation after a failed payment. */
	@Transactional
	@Modifying(clearAutomatically = true, flushAutomatically = true)
	@Query("""
			update Inventory i
			   set i.available = i.available + 1, i.version = i.version + 1
			 where i.saleId = :saleId""")
	int incrementAvailable(@Param("saleId") long saleId);
}
