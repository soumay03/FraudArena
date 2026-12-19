ALTER TABLE fraud_arena.simulations RENAME COLUMN seed TO random_key;

-- Replace the original unnamed check, whose generated name differs by database.
ALTER TABLE fraud_arena.simulations ADD COLUMN tick_speed INTEGER;
UPDATE fraud_arena.simulations SET tick_speed = ticks_per_second;
ALTER TABLE fraud_arena.simulations ALTER COLUMN tick_speed SET NOT NULL;
ALTER TABLE fraud_arena.simulations DROP COLUMN ticks_per_second;
ALTER TABLE fraud_arena.simulations RENAME COLUMN tick_speed TO ticks_per_second;
ALTER TABLE fraud_arena.simulations ADD CONSTRAINT simulations_speed_range CHECK (ticks_per_second BETWEEN 1 AND 20);
