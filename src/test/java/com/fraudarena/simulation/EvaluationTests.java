package com.fraudarena.simulation;

import com.fraudarena.fraud.FraudDecision.Outcome;
import com.fraudarena.transaction.TransferStatus;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static com.fraudarena.transaction.TransferStatus.*;
import static org.assertj.core.api.Assertions.assertThat;

class EvaluationTests {
    private final SimulationReportService.Accumulator result = new SimulationReportService.Accumulator();

    private void add(boolean fraud, Outcome initial, TransferStatus settlement, int n, String amount, long nanos, long samples) {
        result.accept(new SimulationReportService.DecisionGroup(0, fraud, initial, settlement, n,
                new BigDecimal(amount), 20L * n, nanos, samples));
    }

    @Test
    void reconcilesFinalClassificationsMoneyAndWeightedLatencyIncludingHistoricalRows() {
        add(true, Outcome.BLOCK, BLOCKED, 2, "15.55", 4_000_000, 2);
        add(true, Outcome.CHALLENGE, EXPIRED, 1, "20.00", 0, 0);
        add(true, Outcome.ALLOW, COMPLETED, 1, "100.02", 6_000_000, 1);
        add(true, Outcome.CHALLENGE, FAILED, 1, "500.00", 0, 0);
        add(false, Outcome.CHALLENGE, REJECTED, 1, "40.00", 0, 0);
        add(false, Outcome.CHALLENGE, COMPLETED, 1, "12.00", 0, 0);
        add(false, Outcome.ALLOW, FAILED, 2, "40.00", 0, 0);
        add(true, Outcome.CHALLENGE, PENDING, 3, "51.00", 6_000_000, 3);
        var m = result.metrics();
        assertThat(m.attempts()).isEqualTo(12);
        assertThat(m.pendingChallenges()).isEqualTo(3);
        assertThat(m.truePositives()).isEqualTo(3);
        assertThat(m.falseNegatives()).isEqualTo(2);
        assertThat(m.trueNegatives()).isEqualTo(3);
        assertThat(m.falsePositives()).isOne();
        assertThat(m.precision()).isEqualTo(0.75);
        assertThat(m.recall()).isEqualTo(0.6);
        assertThat(m.falsePositiveRate()).isEqualTo(0.25);
        assertThat(m.f1Score()).isEqualTo(6.0 / 9);
        assertThat(m.detectionAccuracy()).isEqualTo(6.0 / 9);
        assertThat(m.balancedScore()).isEqualTo(67.5);
        assertThat(m.fraudLossAmount()).isEqualByComparingTo("100.02");
        assertThat(m.preventedFraudAmount()).isEqualByComparingTo("35.55");
        assertThat(m.settledAmount()).isEqualByComparingTo("112.02");
        assertThat(m.latencySamples()).isEqualTo(6);
        assertThat(m.averageDecisionLatencyMs()).isEqualTo(16.0 / 6);
    }

    @Test
    void undefinedMetricsStayNullAndBothErrorClassesLowerTheBalancedScore() {
        add(true, Outcome.CHALLENGE, PENDING, 1, "5.00", 0, 0);
        var empty = result.metrics();
        assertThat(empty.f1Score()).isNull();
        assertThat(empty.precision()).isNull();
        assertThat(empty.detectionAccuracy()).isNull();
        assertThat(empty.averageDecisionLatencyMs()).isNull();
        add(false, Outcome.ALLOW, COMPLETED, 999, "999", 0, 0);
        assertThat(result.metrics().balancedScore()).isNull();
        add(true, Outcome.ALLOW, COMPLETED, 1, "1", 0, 0);
        assertThat(result.metrics().detectionAccuracy()).isEqualTo(0.999);
        assertThat(result.metrics().balancedScore()).isEqualTo(50);
        add(false, Outcome.BLOCK, BLOCKED, 999, "999", 0, 0);
        assertThat(result.metrics().balancedScore()).isEqualTo(25);
    }
}
