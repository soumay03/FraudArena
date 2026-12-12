package com.fraudarena.transaction;

import com.fraudarena.account.Account;
import com.fraudarena.account.AccountNotFoundException;
import com.fraudarena.account.AccountRepository;
import com.fraudarena.account.AccountService;
import com.fraudarena.common.Money;
import com.fraudarena.fraud.FraudDecision;
import com.fraudarena.fraud.FraudProperties;
import com.fraudarena.fraud.RiskAssessment;
import com.fraudarena.fraud.RiskPolicy;
import com.fraudarena.security.Caller;
import jakarta.persistence.criteria.Predicate;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class TransferService {

    private final AccountRepository accounts;
    private final TransferRepository transfers;
    private final RiskAssessment fraudEngine;
    private final FraudProperties fraudProperties;
    private final TransferRiskContext riskContext;
    private final TransferAudit audit;

    @Value("${arena.review.ttl:15m}")
    private Duration challengeTtl;

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public TransferResult transfer(TransferRequest request, UUID idempotencyKey, Caller caller) {
        return transfer(request, idempotencyKey, caller, null, null, fraudProperties.defaultPolicy());
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public TransferResult simulate(UUID simulationId, TransferRequest request, UUID idempotencyKey, Instant virtualTime,
                                   RiskPolicy policy) {
        return transfer(request, idempotencyKey, null, Objects.requireNonNull(simulationId), virtualTime, policy);
    }

    private TransferResult transfer(TransferRequest request, UUID idempotencyKey, Caller caller,
                                    UUID simulationId, Instant virtualTime, RiskPolicy policy) {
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
        long decisionStart = System.nanoTime();
        var context = riskContext.build(sender, request, timestamp);
        var decision = fraudEngine.evaluate(amount, context, policy);
        long decisionNanos = System.nanoTime() - decisionStart;
        var failureReason = decision.outcome() == FraudDecision.Outcome.ALLOW
                ? settle(sender, receiver, amount) : null;
        var status = switch (decision.outcome()) {
            case ALLOW -> failureReason == null ? TransferStatus.COMPLETED : TransferStatus.FAILED;
            case CHALLENGE -> TransferStatus.PENDING;
            case BLOCK -> TransferStatus.BLOCKED;
        };
        var expiresAt = status == TransferStatus.PENDING ? now.plus(challengeTtl) : null;
        var transfer = transfers.save(new Transfer(request, idempotencyKey, simulationId, timestamp, status,
                failureReason, decision, expiresAt, decisionNanos, policy));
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

    @Transactional(readOnly = true)
    public TransferResponse inSimulation(UUID id, long transferId) {
        return TransferResponse.from(scopedTransfer(id, transferId));
    }

    @Transactional(readOnly = true)
    public TransferHistoryResponse simulationHistory(UUID id, TransferStatus status, FraudDecision.Outcome decision,
            boolean flagged, boolean resolved, String search, Long accountId, Long relatedTo, int page, int size) {
        var related = relatedTo == null ? null : scopedTransfer(id, relatedTo);
        Specification<Transfer> filter = (t, query, cb) -> {
            var conditions = new ArrayList<Predicate>();
            conditions.add(cb.equal(t.get("simulationId"), id));
            if (status != null) conditions.add(cb.equal(t.get("status"), status));
            if (decision != null) conditions.add(cb.equal(t.get("fraudOutcome"), decision));
            if (flagged) conditions.add(cb.notEqual(t.get("fraudOutcome"), FraudDecision.Outcome.ALLOW));
            if (resolved) conditions.add(cb.notEqual(t.get("status"), TransferStatus.PENDING));
            if (accountId != null) conditions.add(cb.or(cb.equal(t.get("senderId"), accountId), cb.equal(t.get("receiverId"), accountId)));
            if (related != null) {
                conditions.add(cb.notEqual(t.get("senderId"), related.getSenderId()));
                conditions.add(cb.notEqual(t.get("fraudOutcome"), FraudDecision.Outcome.ALLOW));
                var sameReceiver = cb.equal(t.get("receiverId"), related.getReceiverId());
                conditions.add(related.getDeviceId() == null ? sameReceiver
                        : cb.or(sameReceiver, cb.equal(t.get("deviceId"), related.getDeviceId())));
            }
            if (search != null && !search.isBlank()) {
                var term = search.strip().toLowerCase(Locale.ROOT);
                String pattern = "%" + term.replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%";
                var matchingAccounts = query.subquery(Long.class);
                var account = matchingAccounts.from(Account.class);
                matchingAccounts.select(account.get("id")).where(cb.equal(account.get("simulationId"), id),
                        cb.like(cb.lower(account.get("ownerName")), pattern, '!'));
                var matches = new ArrayList<Predicate>();
                matches.add(t.get("senderId").in(matchingAccounts));
                matches.add(t.get("receiverId").in(matchingAccounts));
                matches.add(cb.like(cb.lower(t.get("deviceId")), pattern, '!'));
                try {
                    long number = Long.parseLong(term);
                    matches.add(cb.equal(t.get("id"), number));
                    matches.add(cb.equal(t.get("senderId"), number));
                    matches.add(cb.equal(t.get("receiverId"), number));
                } catch (NumberFormatException ignored) {
                    // Names and device identifiers need only the text predicates.
                }
                conditions.add(cb.or(matches.toArray(Predicate[]::new)));
            }
            return cb.and(conditions.toArray(Predicate[]::new));
        };
        var pageable = PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "createdAt", "id"));
        return TransferHistoryResponse.from(transfers.findAll(filter, pageable));
    }

    private Transfer scopedTransfer(UUID id, long transferId) {
        return transfers.findByIdAndSimulationId(transferId, id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Transfer was not found in this simulation."));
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
