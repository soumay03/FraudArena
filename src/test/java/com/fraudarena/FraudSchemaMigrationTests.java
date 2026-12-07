package com.fraudarena;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseBuilder;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseType;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;

import java.math.BigDecimal;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class FraudSchemaMigrationTests {

    @Test
    void upgradesExistingTransfersAndKeepsTheirOriginalOutcomeAndIdempotencyKey() {
        var database = new EmbeddedDatabaseBuilder()
                .setType(EmbeddedDatabaseType.H2)
                .generateUniqueName(true)
                .addScript("schema.sql")
                .build();
        try {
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

            var original = jdbc.queryForMap("""
                    SELECT status, amount, fraud_outcome, fraud_score FROM fraud_arena.transfers
                    WHERE sender_id = 1 AND idempotency_key = ?
                    """, existingKey);
            assertThat(original.get("status")).isEqualTo("COMPLETED");
            assertThat((BigDecimal) original.get("amount")).isEqualByComparingTo("20.00");
            assertThat(original.get("fraud_outcome")).isNull();
            assertThat(original.get("fraud_score")).isNull();
            assertThatThrownBy(() -> jdbc.update("""
                    UPDATE fraud_arena.transfers SET fraud_outcome = 'BLOCK', fraud_score = 70
                    WHERE sender_id = 1 AND idempotency_key = ?
                    """, existingKey)).isInstanceOf(DataIntegrityViolationException.class);
        } finally {
            database.shutdown();
        }
    }
}
