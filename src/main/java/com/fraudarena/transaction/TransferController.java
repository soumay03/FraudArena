package com.fraudarena.transaction;

import com.fraudarena.security.Caller;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
class TransferController {

    private final TransferService transfers;

    @PostMapping(value = "/transfers", consumes = "application/json")
    ResponseEntity<TransferResponse> transfer(
            @RequestHeader("Idempotency-Key") UUID idempotencyKey,
            @Valid @RequestBody TransferRequest request, Authentication actor) {
        var result = transfers.transfer(request, idempotencyKey, Caller.from(actor));
        var status = switch (result.transfer().status()) {
            case COMPLETED -> result.replayed() ? HttpStatus.OK : HttpStatus.CREATED;
            case FAILED -> HttpStatus.CONFLICT;
            case PENDING -> HttpStatus.ACCEPTED;
            case BLOCKED -> HttpStatus.FORBIDDEN;
            case REJECTED, EXPIRED -> HttpStatus.CONFLICT;
        };
        return ResponseEntity.status(status).body(result.transfer());
    }

    @GetMapping("/accounts/{accountId}/transactions")
    TransferHistoryResponse history(
            @PathVariable @Positive long accountId,
            @RequestParam(required = false) TransferStatus status,
            @RequestParam(defaultValue = "0") @PositiveOrZero @Max(1_000_000) int page,
            @RequestParam(defaultValue = "20") @Positive @Max(100) int size, Authentication actor) {
        return transfers.history(accountId, status, page, size, Caller.from(actor));
    }
}
