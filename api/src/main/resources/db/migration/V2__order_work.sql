CREATE TABLE worker_receipts (
    message_key VARCHAR(128) PRIMARY KEY,
    message_type VARCHAR(64) NOT NULL,
    order_id VARCHAR(36),
    status VARCHAR(24),
    processed_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX idx_worker_receipts_order ON worker_receipts (order_id);
