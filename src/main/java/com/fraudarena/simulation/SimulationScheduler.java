package com.fraudarena.simulation;

import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "arena.simulation.scheduler-enabled", matchIfMissing = true)
class SimulationScheduler {

    private final SimulationWorker worker;
    private final Set<UUID> active = ConcurrentHashMap.newKeySet();
    private final ThreadPoolExecutor workers = new ThreadPoolExecutor(4, 4, 0, TimeUnit.SECONDS,
            new SynchronousQueue<>(), Thread.ofPlatform().name("simulation-worker-", 0).factory());
    private Instant pollAfter = Instant.MIN;

    @Scheduled(fixedDelayString = "${arena.simulation.poll-delay:25ms}")
    void dispatch() {
        var now = Instant.now();
        if (now.isBefore(pollAfter)) {
            return;
        }
        pollAfter = now.plusSeconds(1);
        for (var tick : worker.scheduledTicks()) {
            if (tick.getNextTickAt().isAfter(now)) {
                if (tick.getNextTickAt().isBefore(pollAfter)) {
                    pollAfter = tick.getNextTickAt();
                }
                break;
            }
            pollAfter = now;
            var id = tick.getId();
            if (active.add(id)) {
                try {
                    workers.execute(() -> run(id, now));
                } catch (RejectedExecutionException exception) {
                    active.remove(id);
                    break;
                }
            }
        }
    }

    private void run(UUID id, Instant dispatchedAt) {
        try {
            worker.tick(id, dispatchedAt);
        } catch (RuntimeException exception) {
            log.atWarn().addKeyValue("simulationId", id).setCause(exception).log("Simulation tick rolled back");
            worker.backoff(id, dispatchedAt);
        } finally {
            active.remove(id);
        }
    }

    @PreDestroy
    void close() {
        workers.shutdown();
        try {
            if (!workers.awaitTermination(5, TimeUnit.SECONDS)) {
                workers.shutdownNow();
            }
        } catch (InterruptedException exception) {
            workers.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }
}
