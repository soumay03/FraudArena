ALTER TABLE fraud_arena.transfers ADD COLUMN decision_latency_nanos BIGINT CHECK (decision_latency_nanos >= 0);
ALTER TABLE fraud_arena.transfers ADD COLUMN challenge_threshold INTEGER;
ALTER TABLE fraud_arena.transfers ADD COLUMN block_threshold INTEGER;
ALTER TABLE fraud_arena.transfers ADD CONSTRAINT transfers_thresholds CHECK (
    (challenge_threshold IS NULL AND block_threshold IS NULL) OR
    (challenge_threshold IS NOT NULL AND block_threshold IS NOT NULL AND
     challenge_threshold BETWEEN 1 AND 99 AND block_threshold BETWEEN challenge_threshold + 1 AND 100)
);

ALTER TABLE fraud_arena.simulation_bots ADD COLUMN enabled BOOLEAN NOT NULL DEFAULT TRUE;
ALTER TABLE fraud_arena.simulations ADD COLUMN challenge_threshold INTEGER;
ALTER TABLE fraud_arena.simulations ADD COLUMN block_threshold INTEGER;
ALTER TABLE fraud_arena.simulations ADD CONSTRAINT simulations_thresholds CHECK (
    (challenge_threshold IS NULL AND block_threshold IS NULL) OR
    (challenge_threshold IS NOT NULL AND block_threshold IS NOT NULL AND
     challenge_threshold BETWEEN 1 AND 99 AND block_threshold BETWEEN challenge_threshold + 1 AND 100)
);

CREATE TABLE fraud_arena.simulation_rule_weights (
    simulation_id UUID NOT NULL REFERENCES fraud_arena.simulations(id),
    rule_id VARCHAR(64) NOT NULL,
    points INTEGER NOT NULL CHECK (points BETWEEN 0 AND 100),
    PRIMARY KEY (simulation_id, rule_id)
);
