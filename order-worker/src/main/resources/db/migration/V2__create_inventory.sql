-- Durable stock counter. The hot counter lives in Redis (sale:{saleId}:stock);
-- this row is decremented by order-worker with
--   UPDATE inventory SET available = available - 1 WHERE sale_id = ? AND available > 0
-- and the CHECK constraint is the last line of defence against overselling.
CREATE TABLE inventory (
    sale_id   BIGINT NOT NULL,
    available INT    NOT NULL,
    version   BIGINT NOT NULL DEFAULT 0,
    PRIMARY KEY (sale_id),
    CONSTRAINT chk_inventory_available CHECK (available >= 0),
    CONSTRAINT fk_inventory_sale FOREIGN KEY (sale_id) REFERENCES sales (id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;
