package com.fraudarena.fraud;

import java.util.List;

public record FraudDecision(Outcome outcome, long score, List<RuleResult> triggeredRules) {

    public FraudDecision {
        triggeredRules = List.copyOf(triggeredRules);
    }

    public enum Outcome {
        ALLOW,
        CHALLENGE,
        BLOCK
    }
}
