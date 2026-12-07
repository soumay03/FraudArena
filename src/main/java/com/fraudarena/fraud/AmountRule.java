package com.fraudarena.fraud;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;

@Component
@RequiredArgsConstructor
class AmountRule implements FraudRule {

    private final FraudProperties properties;

    @Override
    public RuleResult evaluate(BigDecimal amount, AccountContext context) {
        var settings = properties.amount();
        if (amount.compareTo(settings.threshold()) >= 0) {
            return new RuleResult("AMOUNT", settings.points(),
                    "Amount meets or exceeds the configured threshold of " + settings.threshold() + ".");
        }
        return new RuleResult("AMOUNT", 0, "Amount is below the configured threshold.");
    }
}
