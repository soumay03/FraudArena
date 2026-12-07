package com.fraudarena.transaction;

import com.fraudarena.account.AccountRepository;
import com.fraudarena.account.AccountService;
import com.fraudarena.security.Caller;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import static com.fraudarena.transaction.TransferStatus.COMPLETED;
import static com.fraudarena.transaction.TransferStatus.EXPIRED;
import static com.fraudarena.transaction.TransferStatus.FAILED;
import static com.fraudarena.transaction.TransferStatus.PENDING;
import static com.fraudarena.transaction.TransferStatus.REJECTED;

@Service
@RequiredArgsConstructor
public class TransferReviewService {

    private final TransferRepository transfers;
    private final AccountRepository accounts;
    private final TransferService settlement;
    private final TransferAudit audit;

    @Transactional
    public TransferResponse verify(long id, UUID simulationId, Verification request, Caller caller) {
        var transfer = lockScoped(id, simulationId);
        if (simulationId == null && accounts.findById(transfer.getSenderId())
                .filter(sender -> AccountService.canAccess(sender, caller)).isEmpty()) {
            throw notFound();
        }
        var now = now();
        if (validatePending(transfer, now)) {
            if (transfer.getVerifiedAt() != null) {
                if (request.passed()) {
                    return TransferResponse.from(transfer);
                }
                throw conflict("Verification has already passed.");
            }
            if (request.passed()) {
                transfer.verify(now);
                audit.record(transfer, PENDING, "VERIFIED", caller.name(), now, null);
            } else {
                resolve(transfer, REJECTED, null, "VERIFICATION_FAILED", caller.name(), now, null);
            }
        }
        return TransferResponse.from(transfer);
    }

    @Transactional
    public TransferResponse review(long id, UUID simulationId, Review request, Caller caller) {
        requireReviewer(caller);
        var transfer = lockScoped(id, simulationId);
        if (!validatePending(transfer, now())) {
            return TransferResponse.from(transfer);
        }
        if (request.decision() == ReviewDecision.REJECT) {
            resolve(transfer, REJECTED, null, "REVIEW_REJECTED", caller.name(), now(), request.reason());
            return TransferResponse.from(transfer);
        }
        if (transfer.getVerifiedAt() == null) {
            throw conflict("Simulated verification must pass before approval.");
        }
        var pair = settlement.lockAccounts(transfer.getSenderId(), transfer.getReceiverId(), simulationId);
        var now = now();
        // The balance locks may have taken long enough for the challenge to expire.
        if (validatePending(transfer, now)) {
            var failure = settlement.settle(pair.sender(), pair.receiver(), transfer.getAmount());
            resolve(transfer, failure == null ? COMPLETED : FAILED, failure,
                    failure == null ? "REVIEW_APPROVED" : "SETTLEMENT_FAILED", caller.name(), now, request.reason());
        }
        return TransferResponse.from(transfer);
    }

    @Transactional(readOnly = true)
    public List<AuditEntry> audit(long id, UUID simulationId, Caller caller) {
        var transfer = transfers.findById(id).filter(row -> Objects.equals(row.getSimulationId(), simulationId))
                .orElseThrow(TransferReviewService::notFound);
        if (simulationId == null && !caller.admin() && !caller.reviewer()
                && List.of(transfer.getSenderId(), transfer.getReceiverId()).stream()
                .map(accounts::findById).flatMap(java.util.Optional::stream)
                .noneMatch(account -> AccountService.canAccess(account, caller))) {
            throw notFound();
        }
        return audit.history(id);
    }

    @Transactional(readOnly = true)
    public TransferHistoryResponse queue(TransferStatus status, int page, int size, Caller caller) {
        requireReviewer(caller);
        return settlement.scopeHistory(null, status, page, size);
    }

    List<Long> due() {
        return transfers.dueChallenges(PENDING, now(), PageRequest.ofSize(100));
    }

    @Transactional
    public void expire(long id) {
        transfers.findByIdForUpdate(id).filter(transfer -> transfer.getStatus() == PENDING)
                .ifPresent(transfer -> validatePending(transfer, now()));
    }

    private Transfer lockScoped(long id, UUID simulationId) {
        return transfers.findByIdForUpdate(id).filter(transfer -> Objects.equals(transfer.getSimulationId(), simulationId))
                .orElseThrow(TransferReviewService::notFound);
    }

    private boolean validatePending(Transfer transfer, Instant now) {
        if (transfer.getStatus() != PENDING) {
            throw conflict("The transfer is no longer pending.");
        }
        if (!now.isBefore(transfer.getChallengeExpiresAt())) {
            resolve(transfer, EXPIRED, null, "EXPIRED", "system", now, null);
            return false;
        }
        return true;
    }

    private void resolve(Transfer transfer, TransferStatus status, TransferFailureReason failure, String action,
                         String actor, Instant at, String detail) {
        transfer.resolve(status, failure);
        audit.record(transfer, PENDING, action, actor, at, detail);
    }

    private static void requireReviewer(Caller caller) {
        if (!caller.admin() && !caller.reviewer()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Reviewer role required.");
        }
    }

    private static Instant now() {
        return Instant.now().truncatedTo(ChronoUnit.MICROS);
    }

    private static ResponseStatusException notFound() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "Transfer was not found in this scope.");
    }

    private static ResponseStatusException conflict(String message) {
        return new ResponseStatusException(HttpStatus.CONFLICT, message);
    }

    public enum ReviewDecision { APPROVE, REJECT }

    public record Verification(@NotNull Boolean passed) {
    }

    public record Review(@NotNull ReviewDecision decision, @NotBlank @Size(max = 300) String reason) {
    }

    public record AuditEntry(String fromStatus, String toStatus, String action, String actor, Instant occurredAt,
                             String detail) {
    }
}
