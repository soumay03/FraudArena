package com.fraudarena.fraud;

import java.math.BigDecimal;

public interface FraudRule {

    RuleResult evaluate(BigDecimal amount, AccountContext context);
}
