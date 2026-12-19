package com.fraudarena;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationVersion;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;

import java.math.BigDecimal;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class FraudSchemaMigrationTests {

    @Test
    void upgradesExistingTransfersAndPreservesSimulationProgress() {
        String mainUrl = System.getenv("ARENA_TEST_DB_URL");
        var database = new SingleConnectionDataSource(
                "jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=PostgreSQL", "sa", "", true);
        if (mainUrl != null && mainUrl.startsWith("jdbc:postgresql:")) {
            String legacyUrl = System.getenv("ARENA_TEST_LEGACY_DB_URL");
            assertThat(legacyUrl).as("Use a second empty PostgreSQL database for the upgrade test")
                    .startsWith("jdbc:postgresql:").isNotEqualTo(mainUrl);
            database = new SingleConnectionDataSource(legacyUrl, System.getenv("ARENA_TEST_DB_USERNAME"),
                    System.getenv("ARENA_TEST_DB_PASSWORD"), true);
            assertThat(new JdbcTemplate(database).queryForObject(
                    "select count(*) from information_schema.schemata where schema_name = 'fraud_arena'", Integer.class))
                    .as("Legacy upgrade fixture requires a fresh database").isZero();
        }
        try {
            new ResourceDatabasePopulator(new ClassPathResource("db/migrations/V001__accounts_and_transfers.sql"))
                    .execute(database);
            var jdbc = new JdbcTemplate(database);
            jdbc.update("INSERT INTO fraud_arena.accounts (id, owner_name, balance) VALUES (1, 'Sender', 80)");
            jdbc.update("INSERT INTO fraud_arena.accounts (id, owner_name, balance) VALUES (2, 'Receiver', 20)");
            UUID existingKey = UUID.randomUUID();
            jdbc.update("""
                    INSERT INTO fraud_arena.transfers
                        (sender_id, receiver_id, amount, created_at, status, idempotency_key)
                    VALUES (1, 2, 20, CURRENT_TIMESTAMP, 'COMPLETED', ?)
                    """, existingKey);

            new ResourceDatabasePopulator(new ClassPathResource("db/migrations/V002__fraud_detection.sql"))
                    .execute(database);
            UUID priorChallenge = UUID.randomUUID();
            jdbc.update("""
                    INSERT INTO fraud_arena.transfers
                        (sender_id, receiver_id, amount, created_at, status, idempotency_key, fraud_outcome, fraud_score)
                    VALUES (1, 2, 10000, CURRENT_TIMESTAMP, 'PENDING', ?, 'CHALLENGE', 40)
                    """, priorChallenge);
            jdbc.update("""
                    INSERT INTO fraud_arena.transfers
                        (sender_id, receiver_id, amount, created_at, status, idempotency_key, fraud_outcome, fraud_score)
                    VALUES (1, 2, 10000, CURRENT_TIMESTAMP, 'BLOCKED', ?, 'BLOCK', 120)
                    """, UUID.randomUUID());
            var migrations = Flyway.configure().dataSource(database).defaultSchema("fraud_arena")
                    .locations("classpath:db/migrations").baselineOnMigrate(true).baselineVersion("1");
            migrations.target("5").load().migrate();
            UUID existingSession = UUID.randomUUID();
            jdbc.update("""
                    INSERT INTO fraud_arena.simulations (id, owner_principal, name, seed, difficulty,
                        ticks_per_second, max_ticks, current_tick, status, created_at, next_tick_at)
                    VALUES (?, 'operator', 'Existing run', 42, 'NORMAL', 8, 20, 4, 'PAUSED', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
                    """, existingSession);
            migrations.target(MigrationVersion.LATEST).load().migrate();

            assertThat(jdbc.queryForMap("""
                    SELECT random_key, ticks_per_second, current_tick, status FROM fraud_arena.simulations WHERE id = ?
                    """, existingSession)).containsValues(42L, 8, 4, "PAUSED");

            var original = jdbc.queryForMap("""
                    SELECT status, amount, fraud_outcome, fraud_score FROM fraud_arena.transfers
                    WHERE sender_id = 1 AND idempotency_key = ?
                    """, existingKey);
            assertThat(original.get("status")).isEqualTo("COMPLETED");
            assertThat((BigDecimal) original.get("amount")).isEqualByComparingTo("20.00");
            assertThat(original.get("fraud_outcome")).isNull();
            assertThat(original.get("fraud_score")).isNull();
            assertThat(jdbc.queryForObject("select count(decision_latency_nanos) from fraud_arena.transfers", Long.class)).isZero();
            assertThat(jdbc.queryForObject("select balance from fraud_arena.accounts where id=1", BigDecimal.class))
                    .isEqualByComparingTo("80");
            assertThat(jdbc.queryForObject("""
                    SELECT COUNT(*) FROM fraud_arena.transfers
                    WHERE idempotency_key = ? AND challenge_expires_at > created_at
                    """, Long.class, priorChallenge)).isEqualTo(1L);
            assertThat(jdbc.queryForObject("""
                    SELECT fraud_score FROM fraud_arena.transfers WHERE status = 'BLOCKED'
                    """, Long.class)).isEqualTo(100L);
            assertThat(jdbc.queryForObject("""
                    SELECT COUNT(*) FROM fraud_arena.transfer_audit WHERE action = 'IMPORTED'
                    """, Long.class)).isEqualTo(3L);
            assertThatThrownBy(() -> jdbc.update("""
                    UPDATE fraud_arena.transfers SET fraud_outcome = 'BLOCK', fraud_score = 70
                    WHERE sender_id = 1 AND idempotency_key = ?
                    """, existingKey)).isInstanceOf(DataIntegrityViolationException.class);
        } finally {
            database.destroy();
        }
    }
}
