package com.fraudarena.fraud;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

@Component
@RequiredArgsConstructor
public class FraudEngine implements RiskAssessment {

    private final List<FraudRule> rules;
    private final FraudProperties properties;

    public FraudDecision evaluate(BigDecimal amount, AccountContext context) {
        return evaluate(amount, context, properties.defaultPolicy());
    }

    @Override
    public FraudDecision evaluate(BigDecimal amount, AccountContext context, RiskPolicy policy) {
        var triggeredRules = Stream.concat(rules.stream(), Arrays.stream(BehaviorRule.values()))
                .map(rule -> rule.evaluate(amount, context))
                .filter(result -> result.points() > 0)
                .map(result -> new RuleResult(result.ruleId(),
                        policy.weights().getOrDefault(result.ruleId(), result.points()), result.explanation()))
                .filter(result -> result.points() > 0)
                .sorted(Comparator.comparing(RuleResult::ruleId))
                .toList();
        long score = Math.min(100, triggeredRules.stream().mapToLong(RuleResult::points).sum());
        return new FraudDecision(outcomeFor(score, policy), score, triggeredRules);
    }

    private FraudDecision.Outcome outcomeFor(long score, RiskPolicy policy) {
        if (score >= policy.blockThreshold()) {
            return FraudDecision.Outcome.BLOCK;
        }
        if (score >= policy.challengeThreshold()) {
            return FraudDecision.Outcome.CHALLENGE;
        }
        return FraudDecision.Outcome.ALLOW;
    }
}
