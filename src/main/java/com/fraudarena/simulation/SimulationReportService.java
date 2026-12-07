package com.fraudarena.simulation;

import com.fraudarena.fraud.FraudDecision.Outcome;
import com.fraudarena.security.Caller;
import com.fraudarena.transaction.TransferStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
@RequiredArgsConstructor
class SimulationReportService {

    private final SimulationService simulations;
    private final SimulationLedger ledger;
    private final JdbcClient jdbc;

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Report report(UUID id, Caller caller) {
        simulations.requireReportAccess(id, caller);
        var total = new Accumulator();
        var byBot = new HashMap<Integer, Accumulator>();
        var population = ledger.bots(id);
        for (var bot : population) {
            byBot.put(bot.slot(), new Accumulator());
        }
        var groups = jdbc.sql("""
                select a.bot_slot, a.synthetic_fraud, t.fraud_outcome, t.status, count(*) as attempts,
                       sum(t.amount) as amount, sum(t.fraud_score) as score
                from fraud_arena.simulation_attempts a join fraud_arena.transfers t on t.id = a.transfer_id
                where a.simulation_id = :id group by a.bot_slot, a.synthetic_fraud, t.fraud_outcome, t.status
                """).param("id", id)
                .query((row, index) -> new DecisionGroup(row.getInt("bot_slot"), row.getBoolean("synthetic_fraud"),
                        Outcome.valueOf(row.getString("fraud_outcome")), TransferStatus.valueOf(row.getString("status")),
                        row.getLong("attempts"), row.getBigDecimal("amount"), row.getLong("score")))
                .list();
        for (var group : groups) {
            total.accept(group);
            byBot.get(group.slot()).accept(group);
        }
        var overall = total.metrics();
        var rules = jdbc.sql("""
                select h.rule_id, count(*) as hits, sum(case when a.synthetic_fraud then 1 else 0 end) as fraud_hits,
                       sum(h.points) as points
                from fraud_arena.simulation_attempts a
                join fraud_arena.transfer_rule_hits h on h.transfer_id = a.transfer_id
                where a.simulation_id = :id group by h.rule_id order by h.rule_id
                """).param("id", id)
                .query((row, index) -> {
                    long hits = row.getLong("hits");
                    long fraudHits = row.getLong("fraud_hits");
                    long legitimateHits = hits - fraudHits;
                    return new RuleMetrics(row.getString("rule_id"), hits, fraudHits, legitimateHits,
                            row.getLong("points"), ratio(fraudHits, hits),
                            ratio(fraudHits, overall.truePositives() + overall.falseNegatives()),
                            ratio(legitimateHits, overall.falsePositives() + overall.trueNegatives()));
                })
                .list();
        var bots = population.stream()
                .map(bot -> new BotMetrics(bot.slot(), bot.profile(), bot.frequency(), bot.intensity(),
                        bot.difficulty(), byBot.get(bot.slot()).metrics()))
                .toList();
        return new Report(id, overall, bots, rules);
    }

    private static Double ratio(long count, long total) {
        return total == 0 ? null : (double) count / total;
    }

    record Report(UUID simulationId, Metrics overall, List<BotMetrics> bots, List<RuleMetrics> rules) {
    }

    record BotMetrics(int slot, SimulationSettings.Profile profile, int frequency, int intensity,
                      SimulationSettings.Difficulty difficulty, Metrics metrics) {
    }

    record RuleMetrics(String ruleId, long hits, long fraudHits, long legitimateHits, long contributedPoints,
                       Double precision, Double recall, Double falsePositiveRate) {
    }

    record Metrics(long attempts, long truePositives, long falsePositives, long trueNegatives, long falseNegatives,
                   Double precision, Double recall, Double falsePositiveRate, Double meanRiskScore,
                   BigDecimal attemptedAmount, BigDecimal settledAmount, Map<Outcome, Long> decisions,
                   Map<TransferStatus, Long> settlementStatuses) {
    }

    private record DecisionGroup(int slot, boolean fraud, Outcome outcome, TransferStatus status,
                                 long attempts, BigDecimal amount, long score) {
    }

    private static class Accumulator {
        private final Map<Outcome, Long> outcomes = new EnumMap<>(Outcome.class);
        private final Map<TransferStatus, Long> statuses = new EnumMap<>(TransferStatus.class);
        private BigDecimal attempted = BigDecimal.ZERO.setScale(2);
        private BigDecimal settled = BigDecimal.ZERO.setScale(2);
        private long truePositives;
        private long falsePositives;
        private long trueNegatives;
        private long falseNegatives;
        private long score;

        void accept(DecisionGroup group) {
            outcomes.merge(group.outcome(), group.attempts(), Long::sum);
            statuses.merge(group.status(), group.attempts(), Long::sum);
            attempted = attempted.add(group.amount());
            score += group.score();
            if (group.status() == TransferStatus.COMPLETED) {
                settled = settled.add(group.amount());
            }
            boolean flagged = group.outcome() != Outcome.ALLOW;
            if (group.fraud()) {
                if (flagged) {
                    truePositives += group.attempts();
                } else {
                    falseNegatives += group.attempts();
                }
            } else if (flagged) {
                falsePositives += group.attempts();
            } else {
                trueNegatives += group.attempts();
            }
        }

        Metrics metrics() {
            long attempts = truePositives + falsePositives + trueNegatives + falseNegatives;
            return new Metrics(attempts, truePositives, falsePositives, trueNegatives, falseNegatives,
                    ratio(truePositives, truePositives + falsePositives), ratio(truePositives, truePositives + falseNegatives),
                    ratio(falsePositives, falsePositives + trueNegatives), ratio(score, attempts), attempted, settled,
                    Map.copyOf(outcomes), Map.copyOf(statuses));
        }
    }
}
