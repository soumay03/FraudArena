package com.fraudarena.fraud;

import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.ConstructorBinding;
import org.springframework.validation.annotation.Validated;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.Map;
import java.util.TreeMap;

@Validated
@ConfigurationProperties("fraud")
public record FraudProperties(
        @Positive @Max(100) int challengeThreshold,
        @Positive @Max(100) int blockThreshold,
        @NotNull @Valid Amount amount,
        @NotNull @Valid Velocity velocity,
        @NotNull @Valid Device device,
        Map<String, @NotNull @Min(0) @Max(100) Integer> weights
) {

    @ConstructorBinding
    public FraudProperties {
        var normalized = new TreeMap<String, Integer>(String.CASE_INSENSITIVE_ORDER);
        if (weights != null) {
            normalized.putAll(weights);
        }
        weights = java.util.Collections.unmodifiableMap(normalized);
    }

    FraudProperties(int challengeThreshold, int blockThreshold, Amount amount, Velocity velocity, Device device) {
        this(challengeThreshold, blockThreshold, amount, velocity, device, Map.of());
    }

    public RiskPolicy defaultPolicy() {
        var points = new TreeMap<String, Integer>();
        points.put("AMOUNT", amount.points());
        points.put("VELOCITY", velocity.points());
        points.put("DEVICE", device.points());
        for (var rule : BehaviorRule.values()) {
            points.put(rule.name(), rule.points());
        }
        points.replaceAll((id, value) -> weights.getOrDefault(id, value));
        return new RiskPolicy(challengeThreshold, blockThreshold, Map.copyOf(points));
    }

    @AssertTrue(message = "block threshold must be greater than challenge threshold")
    public boolean isThresholdOrderValid() {
        return blockThreshold > challengeThreshold;
    }

    public record Amount(@NotNull @Positive BigDecimal threshold, @Positive @Max(100) int points) {
    }

    public record Velocity(@NotNull Duration window, @Positive long attemptThreshold,
                           @Positive @Max(100) int points) {

        @AssertTrue(message = "velocity window must be positive")
        public boolean isWindowPositive() {
            return window != null && window.isPositive();
        }
    }

    public record Device(@Positive @Max(100) int points) {
    }
}
