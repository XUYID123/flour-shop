-- Batch 5: cart domain schema (owner lock table, items, order deduction idempotency, request receipts, audit, cache invalidation).
CREATE TABLE cart_owner (
    user_id BIGINT NOT NULL,
    PRIMARY KEY (user_id),
    CONSTRAINT ck_cart_owner_id CHECK (user_id > 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='购物车归属行锁表';

CREATE TABLE cart_item (
    user_id  BIGINT   NOT NULL,
    sku_id   BIGINT   NOT NULL,
    quantity SMALLINT NOT NULL,
    PRIMARY KEY (user_id, sku_id),
    CONSTRAINT fk_cart_item_owner FOREIGN KEY (user_id) REFERENCES cart_owner (user_id) ON DELETE CASCADE,
    CONSTRAINT ck_cart_item_sku CHECK (sku_id > 0),
    CONSTRAINT ck_cart_item_quantity CHECK (quantity BETWEEN 1 AND 100)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='购物车明细表';

CREATE TABLE cart_deduction (
    order_no    CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    fingerprint CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    applied_at  DATETIME(3)                                    NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (order_no)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='订单扣减购物车幂等表';

CREATE TABLE cart_cache_invalidation (
    user_id         BIGINT                                         NOT NULL,
    token           CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    queued_at       DATETIME(3)                                    NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    attempts        INT                                            NOT NULL DEFAULT 0,
    next_attempt_at DATETIME(3)                                    NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    trace_id        VARCHAR(64) CHARACTER SET ascii                NULL,
    PRIMARY KEY (user_id),
    KEY idx_cart_cache_invalidation_pending (queued_at, user_id),
    KEY idx_cart_due (next_attempt_at, user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='购物车缓存失效待办表';

CREATE TABLE cart_request (
    user_id         BIGINT                                         NOT NULL,
    request_id      CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    fingerprint     CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    result_quantity SMALLINT UNSIGNED                              NOT NULL,
    expires_at      DATETIME(3)                                    NOT NULL,
    PRIMARY KEY (user_id, request_id),
    KEY idx_cart_request_expiry (expires_at, user_id, request_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='购物车操作幂等回执表';

CREATE TABLE cart_audit (
    id              BIGINT                        NOT NULL AUTO_INCREMENT,
    actor_id        BIGINT                        NULL,
    user_id         BIGINT                        NULL,
    operation       VARCHAR(24) CHARACTER SET ascii NOT NULL,
    sku_id          BIGINT                        NULL,
    before_quantity SMALLINT UNSIGNED             NULL,
    after_quantity  SMALLINT UNSIGNED             NULL,
    reference       VARCHAR(96) CHARACTER SET ascii NULL,
    trace_id        VARCHAR(64) CHARACTER SET ascii NULL,
    result          VARCHAR(24) CHARACTER SET ascii NOT NULL DEFAULT 'OK',
    occurred_at     DATETIME(3)                   NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    KEY idx_cart_audit_recent (occurred_at, user_id),
    KEY idx_cart_audit_owner (user_id),
    KEY idx_cart_audit_actor (actor_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='购物车变更审计表';

CREATE TABLE cart_activity (
    user_id        BIGINT      NOT NULL,
    last_active_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (user_id),
    KEY idx_cart_inactive (last_active_at, user_id),
    CONSTRAINT fk_cart_activity_owner FOREIGN KEY (user_id) REFERENCES cart_owner (user_id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='购物车活跃时间表';

CREATE TABLE cart_retired_user (
    user_id    BIGINT      NOT NULL,
    retired_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (user_id),
    KEY idx_cart_retired_at (retired_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='已注销用户购物车墓碑表';
