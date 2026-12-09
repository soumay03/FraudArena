package com.fraudarena.transaction;

import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

interface TransferRepository extends JpaRepository<Transfer, Long>, JpaSpecificationExecutor<Transfer> {

    Optional<Transfer> findByIdAndSimulationId(long id, UUID simulationId);

    Optional<Transfer> findBySenderIdAndIdempotencyKey(long senderId, UUID idempotencyKey);

    @Query("""
            select t from Transfer t where (t.senderId = :accountId or t.receiverId = :accountId)
            and (:status is null or t.status = :status)
            """)
    Page<Transfer> history(long accountId, TransferStatus status, Pageable pageable);

    @Query("""
            select t from Transfer t
            where ((:direct = true and t.simulationId is null) or t.simulationId = :simulationId)
            and (:status is null or t.status = :status)
            """)
    Page<Transfer> scopeHistory(UUID simulationId, boolean direct, TransferStatus status, Pageable pageable);

    long countBySenderIdAndCreatedAtBetween(long senderId, Instant start, Instant end);

    long countBySenderIdAndStatusAndCreatedAtBetween(long senderId, TransferStatus status, Instant start, Instant end);

    boolean existsBySenderIdAndStatusAndDeviceId(long senderId, TransferStatus status, String deviceId);

    boolean existsBySenderIdAndStatusAndDeviceIdIsNotNull(long senderId, TransferStatus status);

    boolean existsBySenderIdAndStatusAndLocationCode(long senderId, TransferStatus status, String locationCode);

    boolean existsBySenderIdAndStatusAndLocationCodeIsNotNull(long senderId, TransferStatus status);

    boolean existsBySenderIdAndReceiverIdAndStatus(long senderId, long receiverId, TransferStatus status);

    List<Transfer> findTop25BySenderIdAndStatusAndCreatedAtLessThanEqualOrderByCreatedAtDescIdDesc(
            long senderId, TransferStatus status, Instant now);

    @Query("""
            select max(t.createdAt) from Transfer t
            where (t.senderId = :accountId or t.receiverId = :accountId) and t.createdAt <= :now
            """)
    Instant lastActivity(long accountId, Instant now);

    long countBySenderIdAndReceiverIdAndAmountAndCreatedAtBetween(
            long senderId, long receiverId, BigDecimal amount, Instant start, Instant end);

    @Query("""
            select count(distinct t.senderId) from Transfer t where t.receiverId = :receiverId
            and t.status = :status and t.createdAt between :start and :now
            """)
    long receiverSenders(long receiverId, TransferStatus status, Instant start, Instant now);

    @Query("""
            select count(distinct t.senderId) from Transfer t where t.receiverId = :receiverId
            and t.senderId <> :senderId and t.deviceId = :deviceId and t.createdAt between :start and :now
            """)
    long coordinatedSenders(long senderId, long receiverId, String deviceId, Instant start, Instant now);

    @Query(value = """
            select exists (
              select 1 from fraud_arena.transfers a
              join fraud_arena.transfers b on a.receiver_id = b.sender_id
              where a.sender_id = :receiverId and b.receiver_id = :senderId
                and a.receiver_id <> :senderId
                and a.status = 'COMPLETED' and b.status = 'COMPLETED'
                and a.created_at between :start and :now and b.created_at between :start and :now
            )
            """, nativeQuery = true)
    boolean closesCycle(long senderId, long receiverId, Instant start, Instant now);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select t from Transfer t where t.id = :id")
    Optional<Transfer> findByIdForUpdate(long id);

    @Query("""
            select t.id from Transfer t where t.status = :status and t.challengeExpiresAt <= :now
            order by t.challengeExpiresAt, t.id
            """)
    List<Long> dueChallenges(TransferStatus status, Instant now, Pageable limit);
}
