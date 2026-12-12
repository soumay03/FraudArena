CREATE TABLE fraud_arena.simulations (
    id UUID PRIMARY KEY,
    owner_principal VARCHAR(100) NOT NULL,
    name VARCHAR(100) NOT NULL,
    seed BIGINT NOT NULL,
    difficulty VARCHAR(12) NOT NULL CHECK (difficulty IN ('EASY', 'NORMAL', 'HARD')),
    ticks_per_second INTEGER NOT NULL CHECK (ticks_per_second BETWEEN 1 AND 10),
    max_ticks INTEGER NOT NULL CHECK (max_ticks BETWEEN 1 AND 1000),
    current_tick INTEGER NOT NULL CHECK (current_tick >= 0 AND current_tick <= max_ticks),
    status VARCHAR(16) NOT NULL CHECK (status IN ('READY', 'RUNNING', 'PAUSED', 'STOPPED', 'COMPLETED')),
    created_at TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    next_tick_at TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    reset_from UUID REFERENCES fraud_arena.simulations(id)
);

CREATE INDEX simulations_due ON fraud_arena.simulations (status, next_tick_at, id);
CREATE INDEX simulations_owner_history ON fraud_arena.simulations (owner_principal, created_at DESC, id);

ALTER TABLE fraud_arena.accounts ADD COLUMN owner_principal VARCHAR(100);
ALTER TABLE fraud_arena.accounts ADD COLUMN simulation_id UUID REFERENCES fraud_arena.simulations(id);
ALTER TABLE fraud_arena.accounts ADD COLUMN created_at TIMESTAMP(6) WITH TIME ZONE;
ALTER TABLE fraud_arena.accounts ADD CONSTRAINT accounts_id_scope UNIQUE (id, simulation_id);
CREATE INDEX accounts_simulation ON fraud_arena.accounts (simulation_id, id);

CREATE TABLE fraud_arena.simulation_bots (
    simulation_id UUID NOT NULL REFERENCES fraud_arena.simulations(id),
    slot INTEGER NOT NULL CHECK (slot >= 0),
    profile VARCHAR(40) NOT NULL,
    account_id BIGINT NOT NULL,
    frequency INTEGER NOT NULL CHECK (frequency BETWEEN 1 AND 100),
    intensity INTEGER NOT NULL CHECK (intensity BETWEEN 1 AND 5),
    difficulty VARCHAR(12) NOT NULL CHECK (difficulty IN ('EASY', 'NORMAL', 'HARD')),
    PRIMARY KEY (simulation_id, slot),
    UNIQUE (account_id),
    FOREIGN KEY (account_id, simulation_id) REFERENCES fraud_arena.accounts (id, simulation_id)
);

CREATE TABLE fraud_arena.simulation_wallets (
    simulation_id UUID NOT NULL REFERENCES fraud_arena.simulations(id),
    slot INTEGER NOT NULL CHECK (slot >= 0),
    account_id BIGINT NOT NULL UNIQUE,
    PRIMARY KEY (simulation_id, slot),
    FOREIGN KEY (account_id, simulation_id) REFERENCES fraud_arena.accounts (id, simulation_id)
);

ALTER TABLE fraud_arena.transfers ADD COLUMN simulation_id UUID REFERENCES fraud_arena.simulations(id);
ALTER TABLE fraud_arena.transfers ADD COLUMN location_code VARCHAR(20);
ALTER TABLE fraud_arena.transfers ADD COLUMN challenge_expires_at TIMESTAMP(6) WITH TIME ZONE;
ALTER TABLE fraud_arena.transfers ADD COLUMN verified_at TIMESTAMP(6) WITH TIME ZONE;
ALTER TABLE fraud_arena.transfers ADD CONSTRAINT transfers_id_scope UNIQUE (id, simulation_id);
ALTER TABLE fraud_arena.transfers ADD CONSTRAINT transfers_sender_scope
    FOREIGN KEY (sender_id, simulation_id) REFERENCES fraud_arena.accounts (id, simulation_id);
ALTER TABLE fraud_arena.transfers ADD CONSTRAINT transfers_receiver_scope
    FOREIGN KEY (receiver_id, simulation_id) REFERENCES fraud_arena.accounts (id, simulation_id);

UPDATE fraud_arena.transfers
SET challenge_expires_at = created_at + INTERVAL '15' MINUTE
WHERE status = 'PENDING';

ALTER TABLE fraud_arena.transfers DROP CONSTRAINT transfers_valid_outcome;
ALTER TABLE fraud_arena.transfers ADD CONSTRAINT transfers_valid_outcome CHECK (
    (status IN ('COMPLETED', 'PENDING', 'BLOCKED', 'REJECTED', 'EXPIRED') AND failure_reason IS NULL)
    OR (status = 'FAILED' AND failure_reason IS NOT NULL
        AND failure_reason IN ('INSUFFICIENT_FUNDS', 'RECEIVER_BALANCE_LIMIT_EXCEEDED'))
);
ALTER TABLE fraud_arena.transfers DROP CONSTRAINT transfers_valid_fraud_decision;
UPDATE fraud_arena.transfers SET fraud_score = 100 WHERE fraud_score > 100;
ALTER TABLE fraud_arena.transfers ADD CONSTRAINT transfers_valid_fraud_decision CHECK (
    (fraud_outcome IS NULL AND fraud_score IS NULL AND device_id IS NULL AND location_code IS NULL
        AND status IN ('COMPLETED', 'FAILED'))
    OR (fraud_outcome IS NOT NULL AND fraud_score BETWEEN 0 AND 100 AND fraud_score IS NOT NULL AND (
        (fraud_outcome = 'ALLOW' AND status IN ('COMPLETED', 'FAILED'))
        OR (fraud_outcome = 'CHALLENGE' AND status IN ('PENDING', 'COMPLETED', 'FAILED', 'REJECTED', 'EXPIRED'))
        OR (fraud_outcome = 'BLOCK' AND status = 'BLOCKED')
    ))
);
ALTER TABLE fraud_arena.transfers ADD CONSTRAINT transfers_challenge_metadata CHECK (
    (fraud_outcome IS NOT DISTINCT FROM 'CHALLENGE' AND challenge_expires_at IS NOT NULL
        AND (status NOT IN ('COMPLETED', 'FAILED') OR verified_at IS NOT NULL))
    OR (fraud_outcome IS DISTINCT FROM 'CHALLENGE' AND challenge_expires_at IS NULL AND verified_at IS NULL)
);

CREATE INDEX transfers_challenge_due ON fraud_arena.transfers (status, challenge_expires_at, id);
CREATE INDEX transfers_scope_history ON fraud_arena.transfers (simulation_id, created_at DESC, id DESC);
CREATE INDEX transfers_receiver_device ON fraud_arena.transfers (receiver_id, device_id, created_at, sender_id);
CREATE INDEX transfers_sender_location ON fraud_arena.transfers (sender_id, status, location_code);

CREATE TABLE fraud_arena.transfer_audit (
    id BIGINT GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY,
    transfer_id BIGINT NOT NULL REFERENCES fraud_arena.transfers(id),
    from_status VARCHAR(16),
    to_status VARCHAR(16) NOT NULL,
    action VARCHAR(32) NOT NULL,
    actor VARCHAR(100) NOT NULL,
    occurred_at TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    detail VARCHAR(500)
);
CREATE INDEX transfer_audit_history ON fraud_arena.transfer_audit (transfer_id, id);

INSERT INTO fraud_arena.transfer_audit (transfer_id, to_status, action, actor, occurred_at)
SELECT id, status, 'IMPORTED', 'migration', created_at FROM fraud_arena.transfers;

CREATE TABLE fraud_arena.simulation_attempts (
    simulation_id UUID NOT NULL,
    ordinal INTEGER NOT NULL CHECK (ordinal >= 0),
    bot_slot INTEGER NOT NULL,
    transfer_id BIGINT NOT NULL UNIQUE,
    synthetic_fraud BOOLEAN NOT NULL,
    PRIMARY KEY (simulation_id, ordinal),
    FOREIGN KEY (simulation_id, bot_slot) REFERENCES fraud_arena.simulation_bots (simulation_id, slot),
    FOREIGN KEY (transfer_id, simulation_id) REFERENCES fraud_arena.transfers (id, simulation_id)
);
