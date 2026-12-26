-- Stage 4.1: Add WeChat Mini Program identity fields to user_account (non-destructive, nullable).
ALTER TABLE user_account
    ADD COLUMN wechat_openid  VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NULL AFTER nickname,
    ADD COLUMN wechat_unionid VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NULL AFTER wechat_openid,
    ADD COLUMN phone          VARCHAR(11) CHARACTER SET ascii COLLATE ascii_bin NULL AFTER wechat_unionid,
    ADD CONSTRAINT uk_user_account_openid UNIQUE (wechat_openid),
    ADD CONSTRAINT ck_user_account_phone CHECK (phone IS NULL OR phone REGEXP '^1[3-9][0-9]{9}$');
