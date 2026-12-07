package com.fraudarena.fraud;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;

@Component
@RequiredArgsConstructor
class VelocityRule implements FraudRule {

    private final FraudProperties properties;

    @Override
    public RuleResult evaluate(BigDecimal amount, AccountContext context) {
        var settings = properties.velocity();
        if (context.recentAttempts() >= settings.attemptThreshold() - 1) {
            return new RuleResult("VELOCITY", settings.points(),
                    "Outgoing attempts including this transfer reached the configured limit of "
                            + settings.attemptThreshold() + ".");
        }
        return new RuleResult("VELOCITY", 0, "Outgoing attempts are below the configured limit.");
    }
}
