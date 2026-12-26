-- Stage 4.2: Extend payment_session & order_main for WeChat Pay V3 JSAPI, corporate transfer, and monthly credit.
ALTER TABLE payment_session
    ADD COLUMN provider          VARCHAR(32)  NOT NULL DEFAULT 'MOCK' AFTER order_no,
    ADD COLUMN prepay_id         VARCHAR(128) NULL AFTER provider,
    ADD COLUMN offline_reference VARCHAR(128) NULL AFTER provider_transaction_no,
    ADD CONSTRAINT ck_payment_session_provider CHECK (provider IN ('MOCK', 'WECHAT_JSAPI', 'CORPORATE_TRANSFER', 'MONTHLY_CREDIT'));

ALTER TABLE order_main
    ADD COLUMN payment_method VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NULL AFTER payment_status;

INSERT INTO permission (permission_code, permission_name) VALUES
    ('payment:confirm', '确认对公转账与月结收款');

INSERT INTO role_permission (role_id, permission_id)
SELECT r.id, p.id
FROM `role` r
CROSS JOIN permission p
WHERE r.role_code = 'ADMIN'
  AND p.permission_code = 'payment:confirm';
