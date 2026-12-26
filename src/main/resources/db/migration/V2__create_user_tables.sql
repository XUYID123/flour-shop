-- Batch 2: user domain schema (accounts, RBAC, permission cache invalidation outbox, addresses).
CREATE TABLE user_account (
    id            BIGINT                                               NOT NULL AUTO_INCREMENT,
    username      VARCHAR(32) CHARACTER SET ascii COLLATE ascii_general_ci NOT NULL,
    password_hash VARCHAR(255)                                         NOT NULL,
    nickname      VARCHAR(64)                                          NULL,
    status        VARCHAR(16)                                          NOT NULL DEFAULT 'ENABLED',
    token_version BIGINT                                               NOT NULL DEFAULT 0,
    created_at    DATETIME(3)                                          NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at    DATETIME(3)                                          NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    CONSTRAINT uk_user_account_username UNIQUE (username),
    CONSTRAINT ck_user_account_status CHECK (status IN ('ENABLED', 'DISABLED')),
    CONSTRAINT ck_user_account_token_version CHECK (token_version >= 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `role` (
    id         BIGINT                                          NOT NULL AUTO_INCREMENT,
    role_code  VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    role_name  VARCHAR(64)                                     NOT NULL,
    status     VARCHAR(16)                                     NOT NULL DEFAULT 'ENABLED',
    remark     VARCHAR(255)                                    NULL,
    created_at DATETIME(3)                                     NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at DATETIME(3)                                     NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    CONSTRAINT uk_role_code UNIQUE (role_code),
    CONSTRAINT ck_role_status CHECK (status IN ('ENABLED', 'DISABLED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE permission (
    id              BIGINT                                           NOT NULL AUTO_INCREMENT,
    permission_code VARCHAR(128) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    permission_name VARCHAR(64)                                      NOT NULL,
    status          VARCHAR(16)                                      NOT NULL DEFAULT 'ENABLED',
    created_at      DATETIME(3)                                      NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at      DATETIME(3)                                      NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    CONSTRAINT uk_permission_code UNIQUE (permission_code),
    CONSTRAINT ck_permission_status CHECK (status IN ('ENABLED', 'DISABLED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE user_role (
    user_id    BIGINT      NOT NULL,
    role_id    BIGINT      NOT NULL,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (user_id, role_id),
    KEY idx_user_role_role_id (role_id),
    CONSTRAINT fk_user_role_user FOREIGN KEY (user_id) REFERENCES user_account (id),
    CONSTRAINT fk_user_role_role FOREIGN KEY (role_id) REFERENCES `role` (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE role_permission (
    role_id       BIGINT      NOT NULL,
    permission_id BIGINT      NOT NULL,
    created_at    DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at    DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (role_id, permission_id),
    KEY idx_role_permission_permission_id (permission_id),
    CONSTRAINT fk_role_permission_role FOREIGN KEY (role_id) REFERENCES `role` (id),
    CONSTRAINT fk_role_permission_permission FOREIGN KEY (permission_id) REFERENCES permission (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- Transactional permission cache invalidation outbox for reliable Redis eviction retries.
CREATE TABLE permission_cache_invalidation (
    user_id         BIGINT                                          NOT NULL,
    key_prefix      VARCHAR(80) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    event_id        CHAR(36) CHARACTER SET ascii COLLATE ascii_bin    NOT NULL,
    attempts        INT                                             NOT NULL DEFAULT 0,
    next_attempt_at DATETIME(3)                                     NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at      DATETIME(3)                                     NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (user_id, key_prefix),
    KEY idx_permission_invalidation_retry (key_prefix, next_attempt_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE user_address (
    id              BIGINT                                         NOT NULL AUTO_INCREMENT,
    user_id         BIGINT                                         NOT NULL,
    receiver        VARCHAR(50)                                    NOT NULL,
    phone           CHAR(11) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    region_code     CHAR(6) CHARACTER SET ascii COLLATE ascii_bin  NOT NULL,
    detail          VARCHAR(200)                                   NOT NULL,
    is_default      BOOLEAN                                        NOT NULL DEFAULT FALSE,
    default_user_id BIGINT GENERATED ALWAYS AS (CASE WHEN is_default = 1 THEN user_id ELSE NULL END) STORED,
    created_at      DATETIME(3)                                    NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at      DATETIME(3)                                    NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    KEY idx_user_address_owner (user_id, id),
    UNIQUE KEY uk_user_address_default (default_user_id),
    CONSTRAINT fk_user_address_account FOREIGN KEY (user_id) REFERENCES user_account (id),
    CONSTRAINT ck_user_address_default CHECK (is_default IN (0, 1)),
    CONSTRAINT ck_user_address_receiver CHECK (CHAR_LENGTH(TRIM(receiver)) > 0),
    CONSTRAINT ck_user_address_phone CHECK (phone REGEXP '^1[3-9][0-9]{9}$'),
    CONSTRAINT ck_user_address_region CHECK (region_code REGEXP '^[0-9]{6}$'),
    CONSTRAINT ck_user_address_detail CHECK (CHAR_LENGTH(TRIM(detail)) > 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- Seed default roles and permissions (no admin account or default password is created here).
INSERT INTO `role` (role_code, role_name, remark) VALUES
    ('USER', '普通用户', '公开注册默认分配的角色'),
    ('ADMIN', '商城管理员', '仅通过受控管理流程分配');

INSERT INTO permission (permission_code, permission_name) VALUES
    ('cart:write:own', '管理自己的购物车'),
    ('order:create', '创建订单'),
    ('order:read:own', '查询自己的订单'),
    ('address:write:own', '管理自己的收货地址'),
    ('product:write', '管理商品及上下架'),
    ('inventory:write', '管理库存批次入库'),
    ('order:read:any', '后台查询订单'),
    ('order:ship', '订单发货'),
    ('payment:mock:admin', '管理模拟支付事件'),
    ('cart:maintain', '购物车重建及人工修正');

INSERT INTO role_permission (role_id, permission_id)
SELECT r.id, p.id
FROM `role` r
CROSS JOIN permission p
WHERE r.role_code = 'USER'
  AND p.permission_code IN (
      'cart:write:own', 'order:create', 'order:read:own', 'address:write:own'
  );

INSERT INTO role_permission (role_id, permission_id)
SELECT r.id, p.id
FROM `role` r
CROSS JOIN permission p
WHERE r.role_code = 'ADMIN'
  AND p.permission_code IN (
      'product:write', 'inventory:write', 'order:read:any', 'order:ship',
      'address:write:own', 'cart:write:own', 'order:create', 'order:read:own',
      'payment:mock:admin', 'cart:maintain'
  );
