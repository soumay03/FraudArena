package com.fraudarena.simulation;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class SimulationSettings {

    static final int MAX_BOTS = 40;
    static final int DEFAULT_INTENSITY = 1;
    static final int DEFAULT_MAX_TICKS = 20;
    static final int MAX_TICKS_PER_SECOND = 20;
    static final int MAX_EVENTS_PER_BOT = 8;
    static final Instant EPOCH = Instant.parse("2025-01-01T10:00:00Z");

    private SimulationSettings() {
    }

    public enum Status { READY, RUNNING, PAUSED, STOPPED, COMPLETED }

    public enum Difficulty { EASY, NORMAL, HARD }

    public enum Action { START, PAUSE, RESUME, STOP, RESET, SET_SPEED, STEP }

    public enum Profile {
        SPEEDSTER(true, 35), HIGH_VALUE(true, 15), ACCOUNT_TAKEOVER(true, 30), CARD_TESTING(true, 25),
        MONEY_MULE(true, 20), CIRCULAR(true, 20), STRUCTURING(true, 20), DORMANT(true, 10),
        COORDINATED(true, 20), REGULAR_SHOPPER(false, 25), HIGH_INCOME(false, 20), FREQUENT_SHOPPER(false, 65),
        BUSINESS(false, 40), SALARY_RECIPIENT(false, 15), OCCASIONAL_HIGH_VALUE(false, 8),
        NEW_CUSTOMER(false, 18), INFREQUENT_USER(false, 5);

        final boolean syntheticFraud;
        final int defaultFrequency;

        Profile(boolean syntheticFraud, int defaultFrequency) {
            this.syntheticFraud = syntheticFraud;
            this.defaultFrequency = defaultFrequency;
        }
    }

    public record Create(@NotBlank @Size(max = 100) String name,
                         @NotNull Difficulty difficulty, @Min(1) @Max(MAX_TICKS_PER_SECOND) int ticksPerSecond,
                         @Min(1) @Max(1000) Integer maxTicks,
                         @Size(min = 1, max = MAX_BOTS) List<@NotNull @Valid Population> population) {
        public Create {
            maxTicks = maxTicks == null ? DEFAULT_MAX_TICKS : maxTicks;
        }
    }

    public record Population(@NotNull Profile profile, @Min(1) @Max(MAX_BOTS) int count,
                             @Min(1) @Max(100) Integer frequency, @Min(1) @Max(5) Integer intensity,
                             Difficulty difficulty, Boolean enabled) {
    }

    public record Command(@NotNull Action action, @Min(1) @Max(MAX_TICKS_PER_SECOND) Integer ticksPerSecond) {
    }

    public record Session(UUID id, String name, Difficulty difficulty, int ticksPerSecond, int maxTicks,
                          int currentTick, Status status, Instant createdAt, UUID resetFrom) {
    }

    public record BotUpdate(@NotNull Boolean enabled, @Min(1) @Max(100) int frequency,
                            @Min(1) @Max(5) int intensity, @NotNull Difficulty difficulty) {
    }

    public record BotChange(@NotNull @PositiveOrZero Integer slot, @NotNull @Valid BotUpdate settings) {
    }

    public record BotChanges(@NotNull @Size(min = 1, max = MAX_BOTS) List<@NotNull @Valid BotChange> bots) {
    }

    record Bot(int slot, Profile profile, long accountId, int frequency, int intensity, Difficulty difficulty,
               boolean enabled) {
        public boolean isAttacker() {
            return profile.syntheticFraud;
        }
    }
}
