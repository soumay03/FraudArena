package com.fraudarena.transaction;

import com.fraudarena.fraud.RuleResult;
import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

@Embeddable
@NoArgsConstructor(access = AccessLevel.PROTECTED)
class TransferRuleHit {

    @Column(nullable = false, length = 64)
    private String ruleId;

    @Column(nullable = false)
    private int points;

    @Column(nullable = false, length = 500)
    private String explanation;

    TransferRuleHit(RuleResult result) {
        this.ruleId = result.ruleId();
        this.points = result.points();
        this.explanation = result.explanation();
    }

    RuleResult toResult() {
        return new RuleResult(ruleId, points, explanation);
    }
}
