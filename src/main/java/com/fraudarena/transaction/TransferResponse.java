package com.fraudarena.transaction;

import com.fraudarena.fraud.FraudDecision;

import java.math.BigDecimal;
import java.time.Instant;

public record TransferResponse(
        long id,
        long senderId,
        long receiverId,
        BigDecimal amount,
        Instant createdAt,
        TransferStatus status,
        TransferFailureReason failureReason,
        FraudDecision fraudDecision,
        Instant challengeExpiresAt,
        Instant verifiedAt,
        String deviceId,
        String locationCode,
        Long decisionLatencyNanos,
        Integer challengeThreshold,
        Integer blockThreshold
) {

    static TransferResponse from(Transfer transfer) {
        return new TransferResponse(transfer.getId(), transfer.getSenderId(), transfer.getReceiverId(),
                transfer.getAmount(), transfer.getCreatedAt(), transfer.getStatus(), transfer.getFailureReason(),
                transfer.fraudDecision(), transfer.getChallengeExpiresAt(), transfer.getVerifiedAt(),
                transfer.getDeviceId(), transfer.getLocationCode(), transfer.getDecisionLatencyNanos(),
                transfer.getChallengeThreshold(), transfer.getBlockThreshold());
    }
}
