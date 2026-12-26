-- Batch 4: inventory domain schema (SKU aggregate stock, FEFO batches, ledger, receipt idempotency, reservations).
-- Reuses shared rocketmq_outbox / rocketmq_inbox from V1__init_messaging_tables.sql.
CREATE TABLE sku_stock (
    sku_id       BIGINT                                          NOT NULL,
    warehouse_id VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    available    BIGINT                                          NOT NULL DEFAULT 0,
    reserved     BIGINT                                          NOT NULL DEFAULT 0,
    committed    BIGINT                                          NOT NULL DEFAULT 0,
    unavailable  BIGINT                                          NOT NULL DEFAULT 0,
    version      BIGINT                                          NOT NULL DEFAULT 1,
    created_at   DATETIME(3)                                     NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at   DATETIME(3)                                     NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (sku_id, warehouse_id),
    CONSTRAINT ck_sku_stock_quantity CHECK (available >= 0 AND reserved >= 0 AND committed >= 0 AND unavailable >= 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='SKU仓库汇总库存表';

CREATE TABLE stock_batch (
    batch_id         BIGINT                                          NOT NULL AUTO_INCREMENT,
    sku_id           BIGINT                                          NOT NULL,
    warehouse_id     VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    batch_no         VARCHAR(64) COLLATE utf8mb4_0900_bin            NOT NULL,
    manufactured_on  DATE                                            NOT NULL,
    expires_on       DATE                                            NOT NULL,
    quality_status   VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL DEFAULT 'SELLABLE',
    initial_quantity INT                                             NOT NULL,
    available        BIGINT                                          NOT NULL DEFAULT 0,
    reserved         BIGINT                                          NOT NULL DEFAULT 0,
    committed        BIGINT                                          NOT NULL DEFAULT 0,
    unavailable      BIGINT                                          NOT NULL DEFAULT 0,
    version          BIGINT                                          NOT NULL DEFAULT 1,
    created_at       DATETIME(3)                                     NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at       DATETIME(3)                                     NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (batch_id),
    UNIQUE KEY uk_sku_warehouse_batch (sku_id, warehouse_id, batch_no),
    KEY idx_stock_batch_fefo (sku_id, warehouse_id, quality_status, expires_on, batch_id),
    CONSTRAINT fk_batch_stock FOREIGN KEY (sku_id, warehouse_id) REFERENCES sku_stock (sku_id, warehouse_id),
    CONSTRAINT ck_stock_batch_dates CHECK (expires_on > manufactured_on),
    CONSTRAINT ck_stock_batch_quality CHECK (quality_status IN ('SELLABLE', 'BLOCKED')),
    CONSTRAINT ck_stock_batch_quantity CHECK (
        initial_quantity BETWEEN 1 AND 1000000
        AND available >= 0 AND reserved >= 0 AND committed >= 0 AND unavailable >= 0
    )
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='库存批次表（FEFO）';

CREATE TABLE stock_ledger (
    id               BIGINT                                          NOT NULL AUTO_INCREMENT,
    batch_id         BIGINT                                          NOT NULL,
    operation_no     VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    reason           VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    actor_id         BIGINT                                          NOT NULL,
    delta_available  BIGINT                                          NOT NULL,
    available_before BIGINT                                          NOT NULL,
    available_after  BIGINT                                          NOT NULL,
    created_at       DATETIME(3)                                     NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    UNIQUE KEY uk_stock_ledger_operation (operation_no, batch_id, reason),
    KEY idx_stock_ledger_batch (batch_id, id),
    CONSTRAINT fk_stock_ledger_batch FOREIGN KEY (batch_id) REFERENCES stock_batch (batch_id),
    CONSTRAINT ck_stock_ledger_available CHECK (
        available_before >= 0 AND available_after >= 0
        AND available_after - available_before = delta_available
    )
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='库存变更流水表';

CREATE TABLE stock_batch_receipt (
    actor_id     BIGINT                                           NOT NULL,
    request_key  VARCHAR(128) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    request_hash CHAR(64) CHARACTER SET ascii COLLATE ascii_bin    NOT NULL,
    batch_id     BIGINT                                           NULL,
    created_at   DATETIME(3)                                      NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at   DATETIME(3)                                      NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (actor_id, request_key),
    UNIQUE KEY uk_stock_receipt_batch (batch_id),
    CONSTRAINT fk_stock_receipt_batch FOREIGN KEY (batch_id) REFERENCES stock_batch (batch_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='批次入库幂等凭据表';

CREATE TABLE inventory_reservation (
    order_no     VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    warehouse_id VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    state        VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    request_hash CHAR(64) CHARACTER SET ascii COLLATE ascii_bin    NULL,
    failure_code VARCHAR(40) CHARACTER SET ascii COLLATE ascii_bin NULL,
    payment_no   VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NULL,
    created_at   DATETIME(3)                                     NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at   DATETIME(3)                                     NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (order_no),
    CONSTRAINT ck_inv_reservation_state CHECK (state IN ('PENDING', 'RESERVED', 'REJECTED', 'RELEASED', 'CONFIRMED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='订单库存预占状态表';

CREATE TABLE reservation_item (
    order_no VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    sku_id   BIGINT                                          NOT NULL,
    batch_id BIGINT                                          NOT NULL,
    quantity INT                                             NOT NULL,
    PRIMARY KEY (order_no, sku_id, batch_id),
    CONSTRAINT fk_reservation_item_order FOREIGN KEY (order_no) REFERENCES inventory_reservation (order_no),
    CONSTRAINT fk_reservation_item_batch FOREIGN KEY (batch_id) REFERENCES stock_batch (batch_id),
    CONSTRAINT ck_reservation_item_qty CHECK (quantity BETWEEN 1 AND 100)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='订单库存预占批次明细表';
