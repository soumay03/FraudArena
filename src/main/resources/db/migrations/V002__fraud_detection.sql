BEGIN;

ALTER TABLE fraud_arena.transfers ADD COLUMN IF NOT EXISTS device_id VARCHAR(100);
ALTER TABLE fraud_arena.transfers ADD COLUMN IF NOT EXISTS fraud_outcome VARCHAR(16);
ALTER TABLE fraud_arena.transfers ADD COLUMN IF NOT EXISTS fraud_score BIGINT;

ALTER TABLE fraud_arena.transfers DROP CONSTRAINT IF EXISTS transfers_valid_outcome;
ALTER TABLE fraud_arena.transfers ADD CONSTRAINT transfers_valid_outcome CHECK (
    (status IN ('COMPLETED', 'PENDING', 'BLOCKED') AND failure_reason IS NULL)
    OR (status = 'FAILED' AND failure_reason IS NOT NULL
        AND failure_reason IN ('INSUFFICIENT_FUNDS', 'RECEIVER_BALANCE_LIMIT_EXCEEDED'))
);

ALTER TABLE fraud_arena.transfers DROP CONSTRAINT IF EXISTS transfers_valid_fraud_decision;
ALTER TABLE fraud_arena.transfers ADD CONSTRAINT transfers_valid_fraud_decision CHECK (
    (fraud_outcome IS NULL AND fraud_score IS NULL AND device_id IS NULL AND status IN ('COMPLETED', 'FAILED'))
    OR (fraud_outcome IS NOT NULL AND fraud_score IS NOT NULL AND fraud_score >= 0 AND (
        (fraud_outcome = 'ALLOW' AND status IN ('COMPLETED', 'FAILED'))
        OR (fraud_outcome = 'CHALLENGE' AND status = 'PENDING')
        OR (fraud_outcome = 'BLOCK' AND status = 'BLOCKED')
    ))
);

CREATE TABLE IF NOT EXISTS fraud_arena.transfer_rule_hits (
    transfer_id BIGINT NOT NULL REFERENCES fraud_arena.transfers (id),
    rule_id VARCHAR(64) NOT NULL,
    points INTEGER NOT NULL CHECK (points > 0),
    explanation VARCHAR(500) NOT NULL,
    PRIMARY KEY (transfer_id, rule_id)
);

CREATE INDEX IF NOT EXISTS transfers_sender_device
    ON fraud_arena.transfers (sender_id, status, device_id);

COMMIT;
