package com.fraudarena.fraud;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

import java.util.Map;

public record RiskPolicy(@Min(1) @Max(99) int challengeThreshold, @Min(2) @Max(100) int blockThreshold,
                         @NotNull Map<String, @NotNull @Min(0) @Max(100) Integer> weights) {
    @AssertTrue(message = "Block threshold must exceed challenge threshold")
    public boolean isThresholdOrderValid() {
        return challengeThreshold < blockThreshold;
    }
}
