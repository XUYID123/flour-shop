-- Stage 4.3: Customer tier on user_account and tier-specific wholesale prices on product_sku.
ALTER TABLE user_account
    ADD COLUMN customer_tier VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL DEFAULT 'RETAIL' AFTER status,
    ADD CONSTRAINT ck_user_account_tier CHECK (customer_tier IN ('RETAIL', 'VIP', 'WHOLESALE'));

CREATE TABLE sku_tier_price (
    sku_id     BIGINT                                          NOT NULL,
    tier_code  VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    price_fen  BIGINT                                          NOT NULL,
    updated_at DATETIME(3)                                     NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (sku_id, tier_code),
    CONSTRAINT fk_sku_tier_price_sku FOREIGN KEY (sku_id) REFERENCES product_sku (id),
    CONSTRAINT ck_sku_tier_code CHECK (tier_code IN ('RETAIL', 'VIP', 'WHOLESALE')),
    CONSTRAINT ck_sku_tier_price CHECK (price_fen BETWEEN 1 AND 10000000)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='SKU客户等级专属报价表';
