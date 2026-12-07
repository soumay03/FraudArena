package com.fraudarena.fraud;

import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.math.BigDecimal;
import java.time.Duration;

@Validated
@ConfigurationProperties("fraud")
public record FraudProperties(
        @Positive int challengeThreshold,
        @Positive int blockThreshold,
        @NotNull @Valid Amount amount,
        @NotNull @Valid Velocity velocity,
        @NotNull @Valid Device device
) {

    @AssertTrue(message = "block threshold must be greater than challenge threshold")
    public boolean isThresholdOrderValid() {
        return blockThreshold > challengeThreshold;
    }

    public record Amount(@NotNull @Positive BigDecimal threshold, @Positive int points) {
    }

    public record Velocity(@NotNull Duration window, @Positive long attemptThreshold, @Positive int points) {

        @AssertTrue(message = "velocity window must be positive")
        public boolean isWindowPositive() {
            return window != null && window.isPositive();
        }
    }

    public record Device(@Positive int points) {
    }
}
