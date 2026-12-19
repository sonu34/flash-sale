CREATE TABLE orders (
    id              BIGINT      NOT NULL AUTO_INCREMENT,
    idempotency_key VARCHAR(64) NOT NULL,
    user_id         VARCHAR(64) NOT NULL,
    sale_id         BIGINT      NOT NULL,
    status          VARCHAR(16) NOT NULL,
    created_at      DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    -- Duplicate Kafka deliveries / client retries become harmless inserts that fail here.
    CONSTRAINT uk_orders_idempotency_key UNIQUE (idempotency_key),
    -- One order per user per sale.
    CONSTRAINT uk_orders_user_sale UNIQUE (user_id, sale_id),
    -- uk_orders_user_sale leads with user_id, so it cannot serve lookups by sale_id.
    INDEX idx_orders_sale_id (sale_id),
    CONSTRAINT fk_orders_sale FOREIGN KEY (sale_id) REFERENCES sales (id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;
