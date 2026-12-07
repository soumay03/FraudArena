package com.fraudarena.transaction;

import com.fraudarena.account.Account;
import com.fraudarena.account.AccountNotFoundException;
import com.fraudarena.account.AccountRepository;
import com.fraudarena.account.AccountService;
import com.fraudarena.common.Money;
import com.fraudarena.fraud.FraudDecision;
import com.fraudarena.fraud.RiskAssessment;
import com.fraudarena.security.Caller;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class TransferService {

    private final AccountRepository accounts;
    private final TransferRepository transfers;
    private final RiskAssessment fraudEngine;
    private final TransferRiskContext riskContext;
    private final TransferAudit audit;

    @Value("${arena.review.ttl:15m}")
    private Duration challengeTtl;

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public TransferResult transfer(TransferRequest request, UUID idempotencyKey, Caller caller) {
        return transfer(request, idempotencyKey, caller, null, null);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public TransferResult simulate(UUID simulationId, TransferRequest request, UUID idempotencyKey, Instant virtualTime) {
        return transfer(request, idempotencyKey, null, Objects.requireNonNull(simulationId), virtualTime);
    }

    private TransferResult transfer(TransferRequest request, UUID idempotencyKey, Caller caller,
                                    UUID simulationId, Instant virtualTime) {
        long senderId = request.senderId();
        long receiverId = request.receiverId();
        if (senderId == receiverId) {
            throw new SelfTransferException();
        }

        BigDecimal amount = request.amount().setScale(Money.SCALE);
        var pair = lockAccounts(senderId, receiverId, simulationId);
        var sender = pair.sender();
        var receiver = pair.receiver();
        if (caller != null && !AccountService.canAccess(sender, caller)) {
            throw new AccountNotFoundException(senderId);
        }

        // The sender lock makes a concurrent retry wait for the original outcome to commit.
        var existing = transfers.findBySenderIdAndIdempotencyKey(senderId, idempotencyKey);
        if (existing.isPresent()) {
            var original = existing.get();
            if (original.getReceiverId() != receiverId || original.getAmount().compareTo(amount) != 0
                    || !Objects.equals(original.getDeviceId(), request.deviceId())
                    || !Objects.equals(original.getLocationCode(), request.locationCode())) {
                throw new IdempotencyConflictException();
            }
            return new TransferResult(TransferResponse.from(original), true);
        }

        var now = Instant.now().truncatedTo(ChronoUnit.MICROS);
        var timestamp = virtualTime == null ? now : virtualTime;
        var context = riskContext.build(sender, request, timestamp);
        var decision = fraudEngine.evaluate(amount, context);
        var failureReason = decision.outcome() == FraudDecision.Outcome.ALLOW
                ? settle(sender, receiver, amount) : null;
        var status = switch (decision.outcome()) {
            case ALLOW -> failureReason == null ? TransferStatus.COMPLETED : TransferStatus.FAILED;
            case CHALLENGE -> TransferStatus.PENDING;
            case BLOCK -> TransferStatus.BLOCKED;
        };
        var expiresAt = status == TransferStatus.PENDING ? now.plus(challengeTtl) : null;
        var transfer = transfers.save(new Transfer(request, idempotencyKey, simulationId, timestamp, status,
                failureReason, decision, expiresAt));
        audit.record(transfer, null, "ASSESSED", caller == null ? "simulation" : caller.name(), now, null);
        return new TransferResult(TransferResponse.from(transfer), false);
    }

    @Transactional(readOnly = true)
    public TransferHistoryResponse history(long accountId, TransferStatus status, int page, int size, Caller caller) {
        accounts.findById(accountId).filter(account -> AccountService.canAccess(account, caller))
                .orElseThrow(() -> new AccountNotFoundException(accountId));
        var pageable = PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "createdAt", "id"));
        return TransferHistoryResponse.from(transfers.history(accountId, status, pageable));
    }

    @Transactional(readOnly = true)
    public TransferHistoryResponse scopeHistory(UUID simulationId, TransferStatus status, int page, int size) {
        var pageable = PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "createdAt", "id"));
        return TransferHistoryResponse.from(transfers.scopeHistory(simulationId, simulationId == null, status, pageable));
    }

    AccountPair lockAccounts(long senderId, long receiverId, UUID simulationId) {
        // Both settlement paths acquire the same row locks in ascending order.
        boolean senderFirst = senderId < receiverId;
        var first = scopedAccount(Math.min(senderId, receiverId), simulationId);
        var second = scopedAccount(Math.max(senderId, receiverId), simulationId);
        return senderFirst ? new AccountPair(first, second) : new AccountPair(second, first);
    }

    private Account scopedAccount(long accountId, UUID simulationId) {
        return accounts.findByIdForUpdate(accountId, simulationId, simulationId == null)
                .orElseThrow(() -> new AccountNotFoundException(accountId));
    }

    TransferFailureReason settle(Account sender, Account receiver, BigDecimal amount) {
        if (!sender.hasFunds(amount)) {
            return TransferFailureReason.INSUFFICIENT_FUNDS;
        }
        if (!receiver.canReceive(amount)) {
            return TransferFailureReason.RECEIVER_BALANCE_LIMIT_EXCEEDED;
        }
        sender.debit(amount);
        receiver.credit(amount);
        return null;
    }

    public record TransferResult(TransferResponse transfer, boolean replayed) {
    }

    record AccountPair(Account sender, Account receiver) {
    }
}
