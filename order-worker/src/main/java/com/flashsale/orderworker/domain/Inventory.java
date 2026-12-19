package com.flashsale.orderworker.domain;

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
 * Durable stock for a sale. Change {@code available} only through the atomic
 * queries in {@link com.flashsale.orderworker.repository.InventoryRepository},
 * never by read-modify-write on this entity.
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
