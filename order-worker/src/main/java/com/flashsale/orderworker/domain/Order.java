package com.flashsale.orderworker.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;

@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED) // for JPA
@AllArgsConstructor(access = AccessLevel.PRIVATE)  // for the builder
@Entity
@Table(name = "orders")
public class Order {

	/** Assigned by sale-api on the buy path (see order:id:seq), never generated here. */
	@Id
	private Long id;

	@Column(name = "idempotency_key", nullable = false, length = 64, unique = true)
	private String idempotencyKey;

	@Column(name = "user_id", nullable = false, length = 64)
	private String userId;

	@Column(name = "sale_id", nullable = false)
	private long saleId;

	// VARCHAR, not Hibernate's default MySQL ENUM column, so new statuses need no ALTER.
	@Enumerated(EnumType.STRING)
	@JdbcTypeCode(SqlTypes.VARCHAR)
	@Column(nullable = false, length = 16)
	@Setter
	private OrderStatus status;

	@Column(name = "created_at", nullable = false)
	private Instant createdAt;
}
