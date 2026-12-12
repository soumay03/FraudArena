package com.fraudarena.fraud;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;
import java.util.Map;

import static com.fraudarena.fraud.AccountContext.DeviceFamiliarity.KNOWN;
import static com.fraudarena.fraud.AccountContext.DeviceFamiliarity.UNFAMILIAR;
import static org.assertj.core.api.Assertions.assertThat;

class FraudEngineTests {

    private static final FraudProperties SETTINGS = new FraudProperties(40, 70,
            new FraudProperties.Amount(new BigDecimal("10000.00"), 40),
            new FraudProperties.Velocity(Duration.ofMinutes(5), 6, 50),
            new FraudProperties.Device(30));

    @ParameterizedTest
    @CsvSource({"0, ALLOW", "39, ALLOW", "40, CHALLENGE", "69, CHALLENGE", "70, BLOCK", "100, BLOCK"})
    void decisionThresholdsAreInclusive(int points, FraudDecision.Outcome outcome) {
        FraudRule rule = (amount, context) -> new RuleResult("TEST", points, "Configured test signal.");
        var engine = new FraudEngine(List.of(rule), SETTINGS);

        var decision = engine.evaluate(BigDecimal.ONE, new AccountContext(0, KNOWN));

        assertThat(decision.score()).isEqualTo(points);
        assertThat(decision.outcome()).isEqualTo(outcome);
    }

    @Test
    void addsConfiguredPointsAndReturnsOnlyTriggeredRulesInStableOrder() {
        var engine = new FraudEngine(List.of(new VelocityRule(SETTINGS), new DeviceRule(SETTINGS),
                new AmountRule(SETTINGS)), SETTINGS);

        var decision = engine.evaluate(new BigDecimal("10000.00"), new AccountContext(4, UNFAMILIAR));

        assertThat(decision.score()).isEqualTo(70);
        assertThat(decision.outcome()).isEqualTo(FraudDecision.Outcome.BLOCK);
        assertThat(decision.triggeredRules()).extracting(RuleResult::ruleId).containsExactly("AMOUNT", "DEVICE");
        assertThat(decision.triggeredRules()).allSatisfy(result -> assertThat(result.explanation()).isNotBlank());
    }

    @Test
    void capsTheTotalAndAppliesWeightOverridesWithoutLosingExplanations() {
        var properties = new FraudProperties(40, 70, SETTINGS.amount(), SETTINGS.velocity(), SETTINGS.device(),
                Map.of("device", 0, "AMOUNT", 65));
        var engine = new FraudEngine(List.of(new AmountRule(properties), new VelocityRule(properties),
                new DeviceRule(properties)), properties);
        var decision = engine.evaluate(new BigDecimal("10000.00"), new AccountContext(6, UNFAMILIAR));

        assertThat(decision.score()).isEqualTo(100);
        assertThat(decision.triggeredRules()).extracting(RuleResult::ruleId).containsExactly("AMOUNT", "VELOCITY");
        assertThat(decision.triggeredRules()).extracting(RuleResult::points).containsExactly(65, 50);
    }

    @Test
    void amountRuleUsesInclusiveConfiguredThreshold() {
        var rule = new AmountRule(SETTINGS);
        var context = new AccountContext(0, KNOWN);

        assertThat(rule.evaluate(new BigDecimal("9999.99"), context).points()).isZero();
        assertThat(rule.evaluate(new BigDecimal("10000.00"), context).points()).isEqualTo(40);
    }

    @Test
    void velocityRuleCountsTheCurrentAttemptTowardTheLimit() {
        var rule = new VelocityRule(SETTINGS);

        assertThat(rule.evaluate(BigDecimal.ONE, new AccountContext(4, KNOWN)).points()).isZero();
        assertThat(rule.evaluate(BigDecimal.ONE, new AccountContext(5, KNOWN)).points()).isEqualTo(50);
    }

    @ParameterizedTest
    @EnumSource(AccountContext.DeviceFamiliarity.class)
    void deviceRuleScoresOnlyUnfamiliarDevices(AccountContext.DeviceFamiliarity familiarity) {
        var rule = new DeviceRule(SETTINGS);

        var result = rule.evaluate(BigDecimal.ONE, new AccountContext(0, familiarity));

        assertThat(result.points()).isEqualTo(familiarity == UNFAMILIAR ? 30 : 0);
        assertThat(result.explanation()).isNotBlank();
    }
}
