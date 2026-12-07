package com.fraudarena.fraud;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.Comparator;
import java.util.List;

@Component
@RequiredArgsConstructor
public class FraudEngine {

    private final List<FraudRule> rules;
    private final FraudProperties properties;

    public FraudDecision evaluate(BigDecimal amount, AccountContext context) {
        var triggeredRules = rules.stream()
                .map(rule -> rule.evaluate(amount, context))
                .filter(result -> result.points() > 0)
                .sorted(Comparator.comparing(RuleResult::ruleId))
                .toList();
        long score = triggeredRules.stream().mapToLong(RuleResult::points).sum();
        return new FraudDecision(outcomeFor(score), score, triggeredRules);
    }

    private FraudDecision.Outcome outcomeFor(long score) {
        if (score >= properties.blockThreshold()) {
            return FraudDecision.Outcome.BLOCK;
        }
        if (score >= properties.challengeThreshold()) {
            return FraudDecision.Outcome.CHALLENGE;
        }
        return FraudDecision.Outcome.ALLOW;
    }
}
