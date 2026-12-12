package com.fraudarena.simulation;

import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

interface SimulationRepository extends JpaRepository<Simulation, UUID> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from Simulation s where s.id = :id")
    Optional<Simulation> findByIdForUpdate(UUID id);

    @Query("""
            select s from Simulation s where (:global = true or s.ownerPrincipal = :owner)
            and (:status is null or s.status = :status)
            """)
    Page<Simulation> history(String owner, boolean global, SimulationSettings.Status status, Pageable pageable);

    @Query("""
            select s.id as id, s.nextTickAt as nextTickAt from Simulation s where s.status = :status
            order by s.nextTickAt, s.id
            """)
    List<ScheduledTick> scheduledTicks(SimulationSettings.Status status, Pageable limit);

    interface ScheduledTick {
        UUID getId();

        Instant getNextTickAt();
    }
}
