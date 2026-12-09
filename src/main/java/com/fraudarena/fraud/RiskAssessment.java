package com.fraudarena.fraud;

import java.math.BigDecimal;

public interface RiskAssessment {
    FraudDecision evaluate(BigDecimal amount, AccountContext context, RiskPolicy policy);
}
