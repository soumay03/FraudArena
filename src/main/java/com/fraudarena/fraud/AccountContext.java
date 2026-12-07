package com.fraudarena.fraud;

public record AccountContext(long recentAttempts, DeviceFamiliarity deviceFamiliarity) {

    public enum DeviceFamiliarity {
        UNAVAILABLE,
        NO_BASELINE,
        KNOWN,
        UNFAMILIAR
    }
}
