package com.flashsale.orderworker.repository;

import com.flashsale.orderworker.domain.Sale;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SaleRepository extends JpaRepository<Sale, Long> {
}
