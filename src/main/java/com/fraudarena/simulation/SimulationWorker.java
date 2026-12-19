package com.fraudarena.simulation;

import com.fraudarena.fraud.FraudProperties;
import com.fraudarena.transaction.TransferService;
import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.TimeUnit;

import static com.fraudarena.simulation.SimulationSettings.*;

@Component
@RequiredArgsConstructor
class SimulationWorker {

    private final SimulationRepository simulations;
    private final SimulationLedger ledger;
    private final BotStrategies strategies;
    private final TransferService transfers;
    private final FraudProperties properties;
    private final ForkJoinPool planners = new ForkJoinPool(4);

    List<SimulationRepository.ScheduledTick> scheduledTicks() {
        return simulations.scheduledTicks(Status.RUNNING, PageRequest.ofSize(32));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void tick(UUID simulationId, Instant dispatchedAt) {
        var simulation = simulations.findByIdForUpdate(simulationId).orElse(null);
        if (simulation == null || !simulation.isDue(dispatchedAt)) {
            return;
        }
        applyTick(simulation);
    }

    // Both callers hold the session row lock for the full tick transaction.
    void applyTick(Simulation simulation) {
        var simulationId = simulation.getId();
        var policy = simulation.policy(properties.defaultPolicy());
        var startedAt = Instant.now();
        int tick = simulation.getCurrentTick();
        long randomKey = simulation.getRandomKey();
        var bots = ledger.bots(simulationId);
        var wallets = ledger.wallets(simulationId);
        // Planners perform no I/O. The session transaction applies results in slot and action order.
        var plans = planners.submit(() -> bots.parallelStream().filter(Bot::enabled)
                .map(bot -> new Plan(bot, strategies.plan(randomKey, bot, tick, wallets)))
                .toList()).join();

        for (var plan : plans) {
            int action = 0;
            for (var intent : plan.intents()) {
                int offset = plan.bot().slot() * MAX_EVENTS_PER_BOT + action++;
                int ordinal = tick * MAX_BOTS * MAX_EVENTS_PER_BOT + offset;
                var virtualTime = EPOCH.plusSeconds(60L * tick).plusNanos(TimeUnit.MICROSECONDS.toNanos(offset));
                var key = UUID.nameUUIDFromBytes((simulationId + ":" + ordinal).getBytes(StandardCharsets.UTF_8));
                var result = transfers.simulate(simulationId, intent.request(), key, virtualTime, policy);
                ledger.record(simulationId, ordinal, result.transfer().id(), plan.bot(), intent.syntheticFraud());
            }
        }
        simulation.finishTick(startedAt, Instant.now());
    }

    @Transactional
    public void backoff(UUID id, Instant dispatchedAt) {
        simulations.findByIdForUpdate(id).filter(simulation -> simulation.isDue(dispatchedAt))
                .ifPresent(simulation -> simulation.retryAfter(Instant.now().plusSeconds(5)));
    }

    @PreDestroy
    void close() {
        planners.shutdown();
    }

    private record Plan(Bot bot, List<BotStrategy.Intent> intents) {
        private Plan {
            if (intents.size() > MAX_EVENTS_PER_BOT) {
                throw new IllegalStateException("Bot strategy exceeded the per-tick action limit.");
            }
        }
    }
}
