package com.fraudarena.simulation;

import com.fraudarena.fraud.RiskPolicy;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.MapKeyColumn;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import static com.fraudarena.simulation.SimulationSettings.*;
import static com.fraudarena.simulation.SimulationSettings.Status.*;

@Entity
@Table(schema = "fraud_arena", name = "simulations")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
class Simulation {

    @Id
    private UUID id;

    @Column(nullable = false, length = 100)
    private String ownerPrincipal;

    @Column(nullable = false, length = 100)
    private String name;

    @Column(nullable = false)
    private long randomKey;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 12)
    private Difficulty difficulty;

    private int ticksPerSecond;
    private int maxTicks;
    private int currentTick;

    @Column(nullable = false)
    private boolean defaultBots;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private Status status;

    @Column(nullable = false)
    private Instant createdAt;

    @Column(nullable = false)
    private Instant nextTickAt;

    private UUID resetFrom;
    private Integer challengeThreshold;
    private Integer blockThreshold;

    @ElementCollection
    @CollectionTable(schema = "fraud_arena", name = "simulation_rule_weights", joinColumns = @JoinColumn(name = "simulation_id"))
    @MapKeyColumn(name = "rule_id")
    @Column(name = "points", nullable = false)
    private Map<String, Integer> weights = new HashMap<>();

    RiskPolicy policy(RiskPolicy defaults) {
        return challengeThreshold == null ? defaults : new RiskPolicy(challengeThreshold, blockThreshold, Map.copyOf(weights));
    }

    void setPolicy(RiskPolicy policy) {
        challengeThreshold = policy.challengeThreshold();
        blockThreshold = policy.blockThreshold();
        weights.clear();
        weights.putAll(policy.weights());
    }

    void requireEditable() {
        if (status == COMPLETED || status == STOPPED) {
            throw conflict("This simulation has finished.");
        }
    }

    Simulation(Create config, String ownerPrincipal, UUID resetFrom, Instant now, boolean defaultBots, long randomKey) {
        this.id = UUID.randomUUID();
        this.ownerPrincipal = ownerPrincipal;
        this.name = config.name().strip();
        this.randomKey = randomKey;
        this.difficulty = config.difficulty();
        this.ticksPerSecond = config.ticksPerSecond();
        this.maxTicks = config.maxTicks();
        this.status = READY;
        this.createdAt = now;
        this.nextTickAt = now;
        this.resetFrom = resetFrom;
        this.defaultBots = defaultBots;
    }

    void command(Command command, Instant now) {
        switch (command.action()) {
            case START -> transition(READY, RUNNING, now);
            case PAUSE -> transition(RUNNING, PAUSED, now);
            case RESUME -> transition(PAUSED, RUNNING, now);
            case STOP -> {
                if (status != STOPPED && status != COMPLETED) {
                    status = STOPPED;
                }
            }
            case SET_SPEED -> {
                if (status == COMPLETED || status == STOPPED) {
                    throw conflict("A finished simulation has no running speed.");
                }
                ticksPerSecond = command.ticksPerSecond();
                nextTickAt = now;
            }
            case STEP -> {
                if (status != READY && status != PAUSED) {
                    throw conflict("A single tick requires a ready or paused simulation.");
                }
                status = PAUSED;
            }
            case RESET -> throw new IllegalArgumentException("Reset requires a new simulation.");
        }
    }

    private void transition(Status from, Status to, Instant now) {
        if (status != from) {
            throw conflict("Cannot switch from " + status + " to " + to + ".");
        }
        status = to;
        nextTickAt = now;
    }

    boolean isDue(Instant now) {
        return status == RUNNING && !nextTickAt.isAfter(now);
    }

    void finishTick(Instant startedAt, Instant finishedAt) {
        currentTick++;
        if (currentTick == maxTicks) {
            status = COMPLETED;
        }
        var scheduled = startedAt.plusNanos(1_000_000_000L / ticksPerSecond);
        nextTickAt = scheduled.isAfter(finishedAt) ? scheduled : finishedAt;
    }

    void retryAfter(Instant deadline) {
        nextTickAt = deadline;
    }

    Session response() {
        return new Session(id, name, difficulty, ticksPerSecond, maxTicks, currentTick, status, createdAt,
                resetFrom);
    }

    static ResponseStatusException conflict(String detail) {
        return new ResponseStatusException(HttpStatus.CONFLICT, detail);
    }
}
