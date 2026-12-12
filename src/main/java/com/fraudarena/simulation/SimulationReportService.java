package com.fraudarena.simulation;

import com.fraudarena.fraud.FraudDecision.Outcome;
import com.fraudarena.security.Caller;
import com.fraudarena.transaction.TransferStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.Instant;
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
                       sum(t.amount) as amount, sum(t.fraud_score) as score,
                       sum(t.decision_latency_nanos) as nanos, count(t.decision_latency_nanos) as samples
                from fraud_arena.simulation_attempts a join fraud_arena.transfers t on t.id = a.transfer_id
                where a.simulation_id = :id group by a.bot_slot, a.synthetic_fraud, t.fraud_outcome, t.status
                """).param("id", id)
                .query((row, index) -> new DecisionGroup(row.getInt("bot_slot"), row.getBoolean("synthetic_fraud"),
                        Outcome.valueOf(row.getString("fraud_outcome")), TransferStatus.valueOf(row.getString("status")),
                        row.getLong("attempts"), row.getBigDecimal("amount"), row.getLong("score"),
                        row.getLong("nanos"), row.getLong("samples")))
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
                            ratio(fraudHits, total.fraudAttempts), ratio(legitimateHits, overall.attempts() - total.fraudAttempts));
                })
                .list();
        var bots = population.stream()
                .map(bot -> new BotMetrics(bot.slot(), bot.profile(), bot.frequency(), bot.intensity(),
                        bot.difficulty(), byBot.get(bot.slot()).metrics()))
                .toList();
        var volume = jdbc.sql("""
                select a.ordinal / :stride as tick, count(*) as attempts,
                       sum(case when t.fraud_outcome = 'ALLOW' then 1 else 0 end) as allowed,
                       sum(case when t.fraud_outcome = 'CHALLENGE' then 1 else 0 end) as challenged,
                       sum(case when t.fraud_outcome = 'BLOCK' then 1 else 0 end) as blocked
                from fraud_arena.simulation_attempts a join fraud_arena.transfers t on t.id = a.transfer_id
                where a.simulation_id = :id group by 1 order by 1
                """).param("id", id).param("stride", SimulationSettings.MAX_BOTS * SimulationSettings.MAX_EVENTS_PER_BOT)
                .query((row, index) -> {
                    long challenged = row.getLong("challenged");
                    long blocked = row.getLong("blocked");
                    return new Volume(SimulationSettings.EPOCH.plusSeconds(60L * row.getInt("tick")),
                            row.getLong("attempts"), challenged + blocked, row.getLong("allowed"), challenged, blocked);
                }).list();
        return new Report(id, overall, bots, rules, volume);
    }

    @Transactional(readOnly = true)
    public Label label(UUID id, long transferId, Caller caller) {
        simulations.requireReportAccess(id, caller);
        return jdbc.sql("""
                select a.synthetic_fraud, b.profile from fraud_arena.simulation_attempts a
                join fraud_arena.simulation_bots b on b.simulation_id = a.simulation_id and b.slot = a.bot_slot
                where a.simulation_id = :id and a.transfer_id = :transfer
                """).param("id", id).param("transfer", transferId)
                .query((row, index) -> new Label(row.getBoolean(1), row.getString(2))).optional()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Evaluation label was not found."));
    }

    record Label(boolean syntheticFraud, String profile) {}

    private static Double ratio(long count, long total) {
        return total == 0 ? null : (double) count / total;
    }

    record Volume(Instant at, long attempts, long flagged, long allowed, long challenged, long blocked) {}

    record Report(UUID simulationId, Metrics overall, List<BotMetrics> bots, List<RuleMetrics> rules, List<Volume> volume) {
    }

    record BotMetrics(int slot, SimulationSettings.Profile profile, int frequency, int intensity,
                      SimulationSettings.Difficulty difficulty, Metrics metrics) {
    }

    record RuleMetrics(String ruleId, long hits, long fraudHits, long legitimateHits, long contributedPoints,
                       Double precision, Double recall, Double falsePositiveRate) {
    }

    record Metrics(long attempts, long pendingChallenges, long truePositives, long falsePositives,
                   long trueNegatives, long falseNegatives, Double precision, Double recall, Double f1Score,
                   Double detectionAccuracy, Double falsePositiveRate, Double balancedScore, Double meanRiskScore,
                   BigDecimal attemptedAmount, BigDecimal settledAmount, BigDecimal fraudLossAmount,
                   BigDecimal preventedFraudAmount, Double averageDecisionLatencyMs, long latencySamples,
                   Map<Outcome, Long> decisions, Map<TransferStatus, Long> settlementStatuses) {}

    record DecisionGroup(int slot, boolean fraud, Outcome outcome, TransferStatus status, long attempts,
                         BigDecimal amount, long score, long nanos, long latencySamples) {}

    static class Accumulator {
        private final Map<Outcome, Long> outcomes = new EnumMap<>(Outcome.class);
        private final Map<TransferStatus, Long> statuses = new EnumMap<>(TransferStatus.class);
        private BigDecimal attempted = BigDecimal.ZERO.setScale(2);
        private BigDecimal settled = BigDecimal.ZERO.setScale(2);
        private BigDecimal loss = BigDecimal.ZERO.setScale(2);
        private BigDecimal prevented = BigDecimal.ZERO.setScale(2);
        private long attempts;
        private long fraudAttempts;
        private long nanos;
        private long latencySamples;
        private long truePositives;
        private long falsePositives;
        private long trueNegatives;
        private long falseNegatives;
        private long score;

        void accept(DecisionGroup group) {
            outcomes.merge(group.outcome(), group.attempts(), Long::sum);
            statuses.merge(group.status(), group.attempts(), Long::sum);
            attempted = attempted.add(group.amount());
            attempts += group.attempts();
            if (group.fraud()) {
                fraudAttempts += group.attempts();
            }
            score += group.score();
            nanos += group.nanos();
            latencySamples += group.latencySamples();
            if (group.status() == TransferStatus.COMPLETED) {
                settled = settled.add(group.amount());
            }
            if (group.status() == TransferStatus.PENDING) {
                return;
            }
            // A ledger failure means the fraud gate permitted the attempt, but no funds moved.
            boolean flagged = switch (group.status()) {
                case BLOCKED, REJECTED, EXPIRED -> true;
                case COMPLETED, FAILED -> false;
                case PENDING -> throw new IllegalStateException("Pending challenge has no final decision");
            };
            if (group.fraud()) {
                if (flagged) {
                    truePositives += group.attempts();
                    prevented = prevented.add(group.amount());
                } else {
                    falseNegatives += group.attempts();
                    if (group.status() == TransferStatus.COMPLETED) {
                        loss = loss.add(group.amount());
                    }
                }
            } else if (flagged) {
                falsePositives += group.attempts();
            } else {
                trueNegatives += group.attempts();
            }
        }

        Metrics metrics() {
            long finalized = truePositives + falsePositives + trueNegatives + falseNegatives;
            Double recall = ratio(truePositives, truePositives + falseNegatives);
            Double specificity = ratio(trueNegatives, trueNegatives + falsePositives);
            Double balanced = recall == null || specificity == null ? null : 50.0 * (recall + specificity);
            return new Metrics(attempts, attempts - finalized, truePositives, falsePositives, trueNegatives, falseNegatives,
                    ratio(truePositives, truePositives + falsePositives), recall,
                    ratio(2 * truePositives, 2 * truePositives + falsePositives + falseNegatives),
                    ratio(truePositives + trueNegatives, finalized), ratio(falsePositives, falsePositives + trueNegatives),
                    balanced, ratio(score, attempts), attempted, settled, loss, prevented,
                    latencySamples == 0 ? null : (double) nanos / latencySamples / 1_000_000, latencySamples,
                    Map.copyOf(outcomes), Map.copyOf(statuses));
        }
    }
}
