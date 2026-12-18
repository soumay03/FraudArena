package com.fraudarena.simulation;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

import static com.fraudarena.simulation.SimulationSettings.Bot;
import static com.fraudarena.simulation.SimulationSettings.Difficulty;
import static com.fraudarena.simulation.SimulationSettings.Profile;

@Repository
@RequiredArgsConstructor
class SimulationLedger {

    private final JdbcClient jdbc;

    void deleteSessionData(UUID id) {
        // Wait for reviews and expiry to release transfer locks before removing their audit rows.
        jdbc.sql("select id from fraud_arena.transfers where simulation_id = :id order by id for update")
                .param("id", id).query(row -> {});

        for (var table : List.of("transfer_audit", "transfer_rule_hits")) {
            jdbc.sql("delete from fraud_arena." + table + """
                     where transfer_id in (select id from fraud_arena.transfers where simulation_id = :id)
                    """).param("id", id).update();
        }
        // Delete dependent rows before their parents. Hibernate removes the rule weights with the session.
        for (var table : List.of("simulation_attempts", "transfers", "simulation_bots", "simulation_wallets", "accounts")) {
            jdbc.sql("delete from fraud_arena." + table + " where simulation_id = :id").param("id", id).update();
        }
        jdbc.sql("update fraud_arena.simulations set reset_from = null where reset_from = :id")
                .param("id", id).update();
    }

    void addBot(UUID simulationId, Bot bot) {
        jdbc.sql("""
                insert into fraud_arena.simulation_bots
                    (simulation_id, slot, profile, account_id, frequency, intensity, difficulty, enabled)
                values (:simulation, :slot, :profile, :account, :frequency, :intensity, :difficulty, :enabled)
                """)
                .param("simulation", simulationId).param("slot", bot.slot()).param("profile", bot.profile().name())
                .param("account", bot.accountId()).param("frequency", bot.frequency()).param("intensity", bot.intensity())
                .param("difficulty", bot.difficulty().name()).param("enabled", bot.enabled()).update();
    }

    List<Bot> bots(UUID simulationId) {
        return jdbc.sql("""
                select slot, profile, account_id, frequency, intensity, difficulty, enabled from fraud_arena.simulation_bots
                where simulation_id = :simulation order by slot
                """)
                .param("simulation", simulationId)
                .query((row, index) -> new Bot(row.getInt("slot"), Profile.valueOf(row.getString("profile")),
                        row.getLong("account_id"), row.getInt("frequency"), row.getInt("intensity"),
                        Difficulty.valueOf(row.getString("difficulty")), row.getBoolean("enabled")))
                .list();
    }

    boolean updateBot(UUID id, int slot, SimulationSettings.BotUpdate update) {
        return jdbc.sql("""
                update fraud_arena.simulation_bots set frequency = :frequency, intensity = :intensity,
                       difficulty = :difficulty, enabled = :enabled where simulation_id = :id and slot = :slot
                """).param("id", id).param("slot", slot).param("frequency", update.frequency())
                .param("intensity", update.intensity()).param("difficulty", update.difficulty().name())
                .param("enabled", update.enabled()).update() == 1;
    }

    void addWallet(UUID simulationId, int slot, long accountId) {
        jdbc.sql("""
                insert into fraud_arena.simulation_wallets (simulation_id, slot, account_id)
                values (:simulation, :slot, :account)
                """)
                .param("simulation", simulationId).param("slot", slot).param("account", accountId).update();
    }

    List<Long> wallets(UUID simulationId) {
        return jdbc.sql("""
                select account_id from fraud_arena.simulation_wallets where simulation_id = :simulation order by slot
                """).param("simulation", simulationId).query(Long.class).list();
    }

    void record(UUID simulationId, int ordinal, long transferId, Bot bot, boolean syntheticFraud) {
        jdbc.sql("""
                insert into fraud_arena.simulation_attempts (simulation_id, ordinal, bot_slot, transfer_id, synthetic_fraud)
                values (:simulation, :ordinal, :slot, :transfer, :fraud)
                """)
                .param("simulation", simulationId).param("ordinal", ordinal).param("slot", bot.slot())
                .param("transfer", transferId).param("fraud", syntheticFraud).update();
    }
}
