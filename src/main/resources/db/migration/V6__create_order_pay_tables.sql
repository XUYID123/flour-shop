-- Batch 6: order and pay domain tables (single-DB modular monolith).
-- Reuses shared rocketmq_outbox / rocketmq_inbox from V1__init_messaging_tables.sql.

-- === ORDER DOMAIN ===
CREATE TABLE checkout_quote (
    quote_id             CHAR(36) CHARACTER SET ascii COLLATE ascii_bin    NOT NULL,
    user_id              BIGINT                                            NOT NULL,
    address_id           BIGINT                                            NOT NULL,
    address_snapshot     JSON                                              NOT NULL,
    item_snapshot        JSON                                              NOT NULL,
    currency             CHAR(3) CHARACTER SET ascii COLLATE ascii_bin     NOT NULL,
    goods_amount_fen     BIGINT                                            NOT NULL,
    freight_amount_fen   BIGINT                                            NOT NULL,
    payable_amount_fen   BIGINT                                            NOT NULL,
    total_weight_gram    BIGINT                                            NOT NULL,
    price_hash           CHAR(64) CHARACTER SET ascii COLLATE ascii_bin    NOT NULL,
    freight_rule_version VARCHAR(50)                                       NOT NULL,
    created_at           DATETIME(3)                                       NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    expires_at           DATETIME(3)                                       NOT NULL,
    consumed_order_no    VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NULL,
    PRIMARY KEY (quote_id),
    KEY idx_checkout_quote_expiry (expires_at, quote_id),
    CONSTRAINT ck_checkout_quote_owner CHECK (user_id > 0 AND address_id > 0),
    CONSTRAINT ck_checkout_quote_currency CHECK (currency = 'CNY'),
    CONSTRAINT ck_checkout_quote_amount CHECK (
        goods_amount_fen >= 0 AND freight_amount_fen >= 0
        AND payable_amount_fen = goods_amount_fen + freight_amount_fen
        AND payable_amount_fen <= 1000000000
    ),
    CONSTRAINT ck_checkout_quote_weight CHECK (total_weight_gram BETWEEN 1 AND 500000)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='结算报价快照表';

CREATE TABLE user_order_quota (
    user_id      BIGINT  NOT NULL,
    active_count TINYINT NOT NULL DEFAULT 0,
    PRIMARY KEY (user_id),
    CONSTRAINT ck_user_order_quota CHECK (active_count BETWEEN 0 AND 5)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='用户并发未完成订单配额表';

CREATE TABLE order_main (
    id                  BIGINT                                             NOT NULL AUTO_INCREMENT,
    order_no            VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin  NOT NULL,
    user_id             BIGINT                                             NOT NULL,
    quote_id            CHAR(36) CHARACTER SET ascii COLLATE ascii_bin     NULL,
    seckill_campaign_id VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin  NULL,
    idempotency_key     VARCHAR(128) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    request_hash        CHAR(64) CHARACTER SET ascii COLLATE ascii_bin     NOT NULL,
    order_status        VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin  NOT NULL,
    inventory_status    VARCHAR(20) CHARACTER SET ascii COLLATE ascii_bin  NOT NULL,
    payment_status      VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin  NOT NULL,
    currency            CHAR(3) CHARACTER SET ascii COLLATE ascii_bin      NOT NULL,
    goods_amount_fen    BIGINT                                             NOT NULL,
    freight_amount_fen  BIGINT                                             NOT NULL,
    payable_amount_fen  BIGINT                                             NOT NULL,
    total_weight_gram   BIGINT                                             NOT NULL,
    address_snapshot    JSON                                               NOT NULL,
    item_snapshot       JSON                                               NOT NULL,
    created_at          DATETIME(3)                                        NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    expires_at          DATETIME(3)                                        NULL,
    paid_at             DATETIME(3)                                        NULL,
    received_at         DATETIME(3)                                        NULL,
    payment_no          VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin  NULL,
    refund_no           VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin  NULL,
    close_reason        VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin  NULL,
    close_requested_at  DATETIME(3)                                        NULL,
    close_attempts      INT                                                NOT NULL DEFAULT 0,
    failure_code        VARCHAR(40) CHARACTER SET ascii COLLATE ascii_bin  NULL,
    exception_code      VARCHAR(40) CHARACTER SET ascii COLLATE ascii_bin  NULL,
    version             BIGINT                                             NOT NULL DEFAULT 1,
    PRIMARY KEY (id),
    UNIQUE KEY uk_order_no (order_no),
    UNIQUE KEY uk_order_request (user_id, idempotency_key),
    UNIQUE KEY uk_order_quote (quote_id),
    UNIQUE KEY uk_order_refund (refund_no),
    KEY idx_order_owner_created (user_id, created_at, id),
    KEY idx_order_owner_status_created (user_id, order_status, created_at, id),
    KEY idx_order_status_expiry (order_status, expires_at, id),
    KEY idx_order_status_created (order_status, created_at, id),
    KEY idx_order_created (created_at, id),
    KEY idx_order_closing (order_status, close_requested_at),
    KEY idx_order_seckill_campaign (seckill_campaign_id),
    CONSTRAINT fk_order_quote FOREIGN KEY (quote_id) REFERENCES checkout_quote (quote_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='订单主表';

CREATE TABLE order_cart_cleanup (
    order_no     VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    trace_id     VARCHAR(64) CHARACTER SET ascii                   NULL,
    available_at DATETIME(3)                                       NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    completed_at DATETIME(3)                                       NULL,
    PRIMARY KEY (order_no),
    KEY idx_order_cart_pending (completed_at, order_no),
    KEY idx_cart_cleanup_due (completed_at, available_at, order_no),
    CONSTRAINT fk_order_cart_cleanup FOREIGN KEY (order_no) REFERENCES order_main (order_no)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='下单后购物车扣减待办表';

CREATE TABLE order_cancellation (
    cancellation_no VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin  NOT NULL,
    order_no        VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin  NOT NULL,
    user_id         BIGINT                                             NOT NULL,
    request_key     VARCHAR(128) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    reason          VARCHAR(200)                                       NULL,
    status          VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin  NOT NULL,
    requested_at    DATETIME(3)                                        NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    completed_at    DATETIME(3)                                        NULL,
    failure_code    VARCHAR(40) CHARACTER SET ascii COLLATE ascii_bin  NULL,
    PRIMARY KEY (cancellation_no),
    UNIQUE KEY uk_cancel_order (order_no),
    CONSTRAINT fk_cancellation_order FOREIGN KEY (order_no) REFERENCES order_main (order_no)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='订单取消申请表';

CREATE TABLE order_shipment (
    order_no            VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin  NOT NULL,
    carrier_code        VARCHAR(30) CHARACTER SET ascii COLLATE ascii_bin  NOT NULL,
    tracking_no         VARCHAR(100) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    shipped_at          DATETIME(3)                                        NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    allocation_snapshot JSON                                               NOT NULL,
    PRIMARY KEY (order_no),
    CONSTRAINT fk_shipment_order FOREIGN KEY (order_no) REFERENCES order_main (order_no)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='订单发货批次快照表';

CREATE TABLE order_shipment_request (
    order_no     VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin  NOT NULL,
    actor_id     BIGINT                                             NOT NULL,
    request_key  VARCHAR(128) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    request_hash CHAR(64) CHARACTER SET ascii COLLATE ascii_bin     NOT NULL,
    PRIMARY KEY (order_no, actor_id, request_key),
    CONSTRAINT fk_shipment_request FOREIGN KEY (order_no) REFERENCES order_shipment (order_no)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='订单发货幂等表';

CREATE TABLE seckill_campaign (
    campaign_id       VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    sku_id            BIGINT                                            NOT NULL,
    seckill_price_fen BIGINT                                            NOT NULL,
    total_quota       INT                                               NOT NULL,
    max_per_user      INT                                               NOT NULL,
    starts_at         DATETIME(3)                                       NOT NULL,
    ends_at           DATETIME(3)                                       NOT NULL,
    status            VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    created_at        DATETIME(3)                                       NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (campaign_id),
    CONSTRAINT ck_seckill_price CHECK (seckill_price_fen >= 0),
    CONSTRAINT ck_seckill_quota CHECK (total_quota > 0),
    CONSTRAINT ck_seckill_user_limit CHECK (max_per_user > 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='秒杀活动表';

CREATE TABLE seckill_request (
    request_id        VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin  NOT NULL,
    campaign_id       VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin  NOT NULL,
    user_id           BIGINT                                             NOT NULL,
    sku_id            BIGINT                                             NOT NULL,
    quantity          INT                                                NOT NULL,
    address_id        BIGINT                                             NOT NULL,
    idempotency_key   VARCHAR(128) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    request_hash      CHAR(64) CHARACTER SET ascii COLLATE ascii_bin     NOT NULL,
    order_no          VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin  NOT NULL,
    status            VARCHAR(24) CHARACTER SET ascii COLLATE ascii_bin  NOT NULL,
    failure_code      VARCHAR(40) CHARACTER SET ascii COLLATE ascii_bin  NULL,
    redis_compensated TINYINT(1)                                         NOT NULL DEFAULT 0,
    created_at        DATETIME(3)                                        NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at        DATETIME(3)                                        NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (request_id),
    UNIQUE KEY uk_seckill_idempotency (user_id, idempotency_key),
    UNIQUE KEY uk_seckill_order (order_no),
    KEY idx_seckill_comp_pending (redis_compensated, status, updated_at),
    CONSTRAINT fk_seckill_campaign FOREIGN KEY (campaign_id) REFERENCES seckill_campaign (campaign_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='秒杀请求与补偿状态表';

-- === PAY DOMAIN ===
CREATE TABLE payment_control (
    order_no           VARCHAR(64) NOT NULL,
    user_id            BIGINT      NOT NULL,
    amount_fen         BIGINT      NOT NULL,
    currency           CHAR(3)     NOT NULL,
    state              VARCHAR(16) NOT NULL DEFAULT 'OPEN',
    close_requested    BOOLEAN     NOT NULL DEFAULT FALSE,
    close_requested_at DATETIME(3) NULL,
    refund_status      VARCHAR(16) NULL,
    PRIMARY KEY (order_no),
    KEY idx_control_close (close_requested, close_requested_at),
    CONSTRAINT ck_payment_control_amount CHECK (amount_fen BETWEEN 0 AND 1000000000)
) ENGINE=InnoDB DEFAULT CHARSET=ascii COLLATE=ascii_bin COMMENT='支付控制状态表';

CREATE TABLE payment_session (
    payment_no              VARCHAR(64) NOT NULL,
    order_no                VARCHAR(64) NOT NULL,
    status                  VARCHAR(16) NOT NULL,
    expires_at              DATETIME(3) NOT NULL,
    provider_transaction_no VARCHAR(64) NULL,
    paid_at                 DATETIME(3) NULL,
    PRIMARY KEY (payment_no),
    UNIQUE KEY uk_payment_order (order_no),
    UNIQUE KEY uk_payment_txn (provider_transaction_no),
    CONSTRAINT fk_payment_session_control FOREIGN KEY (order_no) REFERENCES payment_control (order_no)
) ENGINE=InnoDB DEFAULT CHARSET=ascii COLLATE=ascii_bin COMMENT='支付会话表';

CREATE TABLE payment_request (
    user_id     BIGINT       NOT NULL,
    request_key VARCHAR(128) NOT NULL,
    payment_no  VARCHAR(64)  NOT NULL,
    PRIMARY KEY (user_id, request_key),
    CONSTRAINT fk_payment_request_session FOREIGN KEY (payment_no) REFERENCES payment_session (payment_no)
) ENGINE=InnoDB DEFAULT CHARSET=ascii COLLATE=ascii_bin COMMENT='支付发起幂等表';

CREATE TABLE callback_inbox (
    event_id     VARCHAR(64) NOT NULL,
    payload_hash CHAR(64)    NOT NULL,
    payment_no   VARCHAR(64) NOT NULL,
    PRIMARY KEY (event_id),
    CONSTRAINT fk_callback_inbox_session FOREIGN KEY (payment_no) REFERENCES payment_session (payment_no)
) ENGINE=InnoDB DEFAULT CHARSET=ascii COLLATE=ascii_bin COMMENT='支付回调去重表';

CREATE TABLE callback_nonce (
    nonce    VARCHAR(128) NOT NULL,
    event_id VARCHAR(64)  NOT NULL,
    PRIMARY KEY (nonce),
    CONSTRAINT fk_callback_nonce_event FOREIGN KEY (event_id) REFERENCES callback_inbox (event_id)
) ENGINE=InnoDB DEFAULT CHARSET=ascii COLLATE=ascii_bin COMMENT='支付回调Nonce防重放表';

CREATE TABLE mock_provider_event (
    event_id     VARCHAR(64) NOT NULL,
    payment_no   VARCHAR(64) NOT NULL,
    body         MEDIUMBLOB  NOT NULL,
    created_at   DATETIME(3) NOT NULL,
    trace_id     VARCHAR(64) NULL,
    attempts     INT         NOT NULL DEFAULT 0,
    available_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    delivered_at DATETIME(3) NULL,
    PRIMARY KEY (event_id),
    UNIQUE KEY uk_mock_payment (payment_no),
    KEY idx_mock_due (delivered_at, available_at, event_id),
    CONSTRAINT fk_mock_event_session FOREIGN KEY (payment_no) REFERENCES payment_session (payment_no)
) ENGINE=InnoDB DEFAULT CHARSET=ascii COLLATE=ascii_bin COMMENT='Mock支付渠道事件表';

CREATE TABLE payment_refund (
    refund_no   VARCHAR(64) NOT NULL,
    order_no    VARCHAR(64) NOT NULL,
    payment_no  VARCHAR(64) NOT NULL,
    amount_fen  BIGINT      NOT NULL,
    reason      VARCHAR(64) NOT NULL,
    refunded_at DATETIME(3) NOT NULL,
    PRIMARY KEY (refund_no),
    UNIQUE KEY uk_refund_order (order_no),
    CONSTRAINT fk_refund_session FOREIGN KEY (payment_no) REFERENCES payment_session (payment_no)
) ENGINE=InnoDB DEFAULT CHARSET=ascii COLLATE=ascii_bin COMMENT='支付全额退款记录表';
