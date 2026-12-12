package com.fraudarena.account;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface AccountRepository extends JpaRepository<Account, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            select a from Account a where a.id = :id
            and ((:direct = true and a.simulationId is null) or a.simulationId = :simulationId)
            """)
    Optional<Account> findByIdForUpdate(@Param("id") long id, UUID simulationId, boolean direct);

    List<Account> findBySimulationIdOrderById(UUID simulationId);
}
