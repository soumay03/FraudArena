package com.fraudarena.transaction;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

interface TransferRepository extends JpaRepository<Transfer, Long> {

    Optional<Transfer> findBySenderIdAndIdempotencyKey(long senderId, UUID idempotencyKey);

    Page<Transfer> findBySenderIdOrReceiverId(long senderId, long receiverId, Pageable pageable);

    long countBySenderIdAndCreatedAtBetween(long senderId, Instant start, Instant end);

    boolean existsBySenderIdAndStatusAndDeviceId(long senderId, TransferStatus status, String deviceId);

    boolean existsBySenderIdAndStatusAndDeviceIdIsNotNull(long senderId, TransferStatus status);
}
