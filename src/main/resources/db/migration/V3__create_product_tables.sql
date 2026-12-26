-- Batch 3: product domain schema (category, SPU, SKU, transactional cache invalidation outbox).
CREATE TABLE category (
    id         BIGINT      NOT NULL AUTO_INCREMENT COMMENT '分类ID',
    name       VARCHAR(50) NOT NULL COMMENT '分类名称',
    sort       INT         NOT NULL DEFAULT 0 COMMENT '排序值，越小越靠前',
    enabled    TINYINT     NOT NULL DEFAULT 1 COMMENT '是否启用：0禁用，1启用',
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间',
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3) COMMENT '更新时间',
    PRIMARY KEY (id),
    CONSTRAINT uk_category_name UNIQUE (name),
    KEY idx_category_enabled_sort (enabled, sort, id),
    CONSTRAINT ck_category_name CHECK (CHAR_LENGTH(TRIM(name)) > 0),
    CONSTRAINT ck_category_sort CHECK (sort BETWEEN 0 AND 10000),
    CONSTRAINT ck_category_enabled CHECK (enabled IN (0, 1))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='商品分类表';

CREATE TABLE product_spu (
    id              BIGINT        NOT NULL AUTO_INCREMENT COMMENT '商品ID',
    category_id     BIGINT        NOT NULL COMMENT '所属分类',
    name            VARCHAR(100)  NOT NULL,
    brand           VARCHAR(50)   NOT NULL,
    gluten_type     VARCHAR(10)   NOT NULL,
    usage_text      VARCHAR(200)  NOT NULL,
    ingredients     VARCHAR(500)  NOT NULL,
    storage         VARCHAR(500)  NOT NULL,
    shelf_life_days INT           NOT NULL,
    image_url       VARCHAR(2048) NOT NULL,
    status          VARCHAR(20)   NOT NULL DEFAULT 'OFF_SHELF',
    version         BIGINT        NOT NULL DEFAULT 1,
    created_at      DATETIME(3)   NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at      DATETIME(3)   NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    KEY idx_product_category_status (category_id, status, id),
    CONSTRAINT fk_product_category FOREIGN KEY (category_id) REFERENCES category (id),
    CONSTRAINT ck_product_gluten CHECK (gluten_type IN ('HIGH', 'MEDIUM', 'LOW')),
    CONSTRAINT ck_product_status CHECK (status IN ('OFF_SHELF', 'ON_SALE')),
    CONSTRAINT ck_product_shelf_life CHECK (shelf_life_days BETWEEN 1 AND 1095),
    CONSTRAINT ck_product_version CHECK (version >= 1),
    CONSTRAINT ck_product_name CHECK (CHAR_LENGTH(TRIM(name)) > 0),
    CONSTRAINT ck_product_brand CHECK (CHAR_LENGTH(TRIM(brand)) > 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='商品基础信息SPU';

CREATE TABLE product_sku (
    id          BIGINT                                                 NOT NULL AUTO_INCREMENT COMMENT 'SKU主键',
    product_id  BIGINT                                                 NOT NULL COMMENT '所属SPU',
    sku_code    VARCHAR(50) CHARACTER SET ascii COLLATE ascii_general_ci NOT NULL COMMENT '全局编码，不区分大小写',
    spec_name   VARCHAR(100)                                           NOT NULL COMMENT '规格展示名称',
    weight_gram BIGINT                                                 NOT NULL COMMENT '每袋净重，克',
    price_fen   BIGINT                                                 NOT NULL COMMENT '每袋售价，分',
    enabled     BOOLEAN                                                NOT NULL COMMENT '规格是否启用，不等于SPU上架',
    version     BIGINT                                                 NOT NULL DEFAULT 1 COMMENT '乐观锁版本',
    created_at  DATETIME(3)                                            NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at  DATETIME(3)                                            NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    UNIQUE KEY uk_sku_code (sku_code),
    KEY idx_sku_product_enabled (product_id, enabled, id),
    CONSTRAINT fk_sku_product FOREIGN KEY (product_id) REFERENCES product_spu (id),
    CONSTRAINT ck_sku_weight CHECK (weight_gram BETWEEN 100 AND 50000),
    CONSTRAINT ck_sku_price CHECK (price_fen BETWEEN 1 AND 10000000),
    CONSTRAINT ck_sku_enabled CHECK (enabled IN (0, 1)),
    CONSTRAINT ck_sku_version CHECK (version >= 1),
    CONSTRAINT ck_sku_code CHECK (sku_code REGEXP '^[A-Za-z0-9_-]{1,50}$'),
    CONSTRAINT ck_sku_spec CHECK (CHAR_LENGTH(TRIM(spec_name)) > 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='商品销售规格SKU';

-- Transactional outbox for delayed double-delete / retryable product detail cache invalidation.
CREATE TABLE cache_invalidation (
    id         BIGINT                                          NOT NULL AUTO_INCREMENT,
    cache_key  VARCHAR(80) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    type       VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    done       BOOLEAN                                         NOT NULL DEFAULT FALSE,
    execute_at DATETIME(3)                                     NOT NULL,
    created_at DATETIME(3)                                     NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    KEY idx_cache_invalidation_pending (done, id, execute_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='商品详情缓存失效待办表';
