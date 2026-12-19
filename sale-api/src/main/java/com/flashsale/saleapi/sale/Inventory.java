package com.flashsale.saleapi.sale;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * Mapping of the {@code inventory} table. sale-api only creates the row when a
 * sale is created and reads it; stock is changed by order-worker.
 */
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED) // for JPA
@AllArgsConstructor(access = AccessLevel.PRIVATE)  // for the builder
@Entity
@Table(name = "inventory")
public class Inventory {

	@Id
	@Column(name = "sale_id")
	private Long saleId;

	@Column(nullable = false)
	private int available;

	@Version
	@Column(nullable = false)
	private long version;
}
