package com.fraudarena.transaction;

import org.springframework.data.domain.Page;

import java.util.List;

public record TransferHistoryResponse(
        List<TransferResponse> transactions,
        int page,
        int size,
        long totalElements,
        int totalPages
) {

    static TransferHistoryResponse from(Page<Transfer> history) {
        return new TransferHistoryResponse(history.map(TransferResponse::from).getContent(),
                history.getNumber(), history.getSize(), history.getTotalElements(), history.getTotalPages());
    }
}
