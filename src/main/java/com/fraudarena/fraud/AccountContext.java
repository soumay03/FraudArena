package com.fraudarena.fraud;

import java.math.BigDecimal;

public record AccountContext(long recentAttempts, DeviceFamiliarity deviceFamiliarity, Signals signals) {

    public AccountContext(long recentAttempts, DeviceFamiliarity deviceFamiliarity) {
        this(recentAttempts, deviceFamiliarity,
                new Signals(false, 0, 0, 0, false, 0, Long.MAX_VALUE, 0, 0, BigDecimal.ZERO, false, false));
    }

    public record Signals(boolean unfamiliarLocation, long recentFailures, long duplicates, long receiverSenders,
                          boolean closesCycle, long coordinatedSenders, long accountAgeDays, long inactiveDays,
                          int completedSamples, BigDecimal typicalAmount, boolean unfamiliarHour,
                          boolean newCounterparty) {
    }

    public enum DeviceFamiliarity {
        UNAVAILABLE,
        NO_BASELINE,
        KNOWN,
        UNFAMILIAR
    }
}
