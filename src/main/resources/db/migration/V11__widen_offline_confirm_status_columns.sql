-- Stage A5 real E2E fix: widen status columns from VARCHAR(16) to VARCHAR(32) to accommodate 'AWAITING_OFFLINE_CONFIRM' (24 chars).
ALTER TABLE payment_session
    MODIFY COLUMN status VARCHAR(32) NOT NULL;

ALTER TABLE order_main
    MODIFY COLUMN order_status VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL;
