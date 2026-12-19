package com.flashsale.orderworker.repository;

import com.flashsale.orderworker.domain.Order;
import com.flashsale.orderworker.domain.OrderStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

public interface OrderRepository extends JpaRepository<Order, Long> {

	Optional<Order> findByIdempotencyKey(String idempotencyKey);

	boolean existsByUserIdAndSaleId(String userId, long saleId);

	long countBySaleId(long saleId);

	/** Compare-and-set on status; returns 1 if it changed, 0 if the order was not in {@code from}. */
	@Transactional
	@Modifying(clearAutomatically = true, flushAutomatically = true)
	@Query("update Order o set o.status = :to where o.id = :id and o.status = :from")
	int updateStatus(@Param("id") long id, @Param("from") OrderStatus from, @Param("to") OrderStatus to);
}
