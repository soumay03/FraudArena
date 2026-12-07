package com.fraudarena.fraud;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;

@Component
@RequiredArgsConstructor
class DeviceRule implements FraudRule {

    private final FraudProperties properties;

    @Override
    public RuleResult evaluate(BigDecimal amount, AccountContext context) {
        return switch (context.deviceFamiliarity()) {
            case UNFAMILIAR -> new RuleResult("DEVICE", properties.device().points(),
                    "The sender has completed transfers from other devices.");
            case KNOWN -> new RuleResult("DEVICE", 0, "The sender has completed a transfer from this device.");
            case NO_BASELINE -> new RuleResult("DEVICE", 0, "The sender has no completed transfers with device data.");
            case UNAVAILABLE -> new RuleResult("DEVICE", 0, "The request supplied no device ID.");
        };
    }
}
