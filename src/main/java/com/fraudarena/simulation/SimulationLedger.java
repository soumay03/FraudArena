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

    void addBot(UUID simulationId, Bot bot) {
        jdbc.sql("""
                insert into fraud_arena.simulation_bots
                    (simulation_id, slot, profile, account_id, frequency, intensity, difficulty)
                values (:simulation, :slot, :profile, :account, :frequency, :intensity, :difficulty)
                """)
                .param("simulation", simulationId).param("slot", bot.slot()).param("profile", bot.profile().name())
                .param("account", bot.accountId()).param("frequency", bot.frequency()).param("intensity", bot.intensity())
                .param("difficulty", bot.difficulty().name()).update();
    }

    List<Bot> bots(UUID simulationId) {
        return jdbc.sql("""
                select slot, profile, account_id, frequency, intensity, difficulty from fraud_arena.simulation_bots
                where simulation_id = :simulation order by slot
                """)
                .param("simulation", simulationId)
                .query((row, index) -> new Bot(row.getInt("slot"), Profile.valueOf(row.getString("profile")),
                        row.getLong("account_id"), row.getInt("frequency"), row.getInt("intensity"),
                        Difficulty.valueOf(row.getString("difficulty"))))
                .list();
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
