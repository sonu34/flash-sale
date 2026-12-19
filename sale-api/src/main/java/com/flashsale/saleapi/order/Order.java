package com.flashsale.saleapi.order;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.Immutable;

import java.time.Instant;

/** Read-only mapping of the {@code orders} table; orders are written by order-worker. */
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED) // for JPA
@Entity
@Immutable
@Table(name = "orders")
public class Order {

	@Id
	private Long id;

	@Column(name = "idempotency_key", nullable = false, length = 64)
	private String idempotencyKey;

	@Column(name = "user_id", nullable = false, length = 64)
	private String userId;

	@Column(name = "sale_id", nullable = false)
	private long saleId;

	@Column(nullable = false, length = 16)
	private String status;

	@Column(name = "created_at", nullable = false)
	private Instant createdAt;
}
