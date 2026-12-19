CREATE TABLE sales (
    id           BIGINT        NOT NULL AUTO_INCREMENT,
    product_name VARCHAR(255)  NOT NULL,
    price        DECIMAL(10,2) NOT NULL,
    total_stock  INT           NOT NULL,
    start_time   DATETIME(6)   NOT NULL,
    end_time     DATETIME(6)   NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT chk_sales_price       CHECK (price >= 0),
    CONSTRAINT chk_sales_total_stock CHECK (total_stock >= 0),
    CONSTRAINT chk_sales_time_window CHECK (end_time > start_time)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;
