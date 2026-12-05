package com.fraudarena.transaction;

import java.math.BigDecimal;
import java.time.Instant;

public record TransferResponse(
        long id,
        long senderId,
        long receiverId,
        BigDecimal amount,
        Instant createdAt,
        TransferStatus status,
        TransferFailureReason failureReason
) {

    static TransferResponse from(Transfer transfer) {
        return new TransferResponse(transfer.getId(), transfer.getSenderId(), transfer.getReceiverId(),
                transfer.getAmount(), transfer.getCreatedAt(), transfer.getStatus(), transfer.getFailureReason());
    }
}
