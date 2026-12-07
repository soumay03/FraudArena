package com.fraudarena.transaction;

import com.fraudarena.account.Account;
import com.fraudarena.account.AccountNotFoundException;
import com.fraudarena.account.AccountRepository;
import com.fraudarena.common.Money;
import com.fraudarena.fraud.AccountContext;
import com.fraudarena.fraud.AccountContext.DeviceFamiliarity;
import com.fraudarena.fraud.FraudDecision;
import com.fraudarena.fraud.FraudEngine;
import com.fraudarena.fraud.FraudProperties;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.UUID;

@Service
@RequiredArgsConstructor
class TransferService {

    private final AccountRepository accounts;
    private final TransferRepository transfers;
    private final FraudEngine fraudEngine;
    private final FraudProperties fraudProperties;

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public TransferResult transfer(TransferRequest request, UUID idempotencyKey) {
        long senderId = request.senderId();
        long receiverId = request.receiverId();
        if (senderId == receiverId) {
            throw new SelfTransferException();
        }

        BigDecimal amount = request.amount().setScale(Money.SCALE);
        boolean senderFirst = senderId < receiverId;
        // Lock in the same order even when transfers go in opposite directions.
        var first = accounts.findByIdForUpdate(Math.min(senderId, receiverId));
        var second = accounts.findByIdForUpdate(Math.max(senderId, receiverId));
        var sender = (senderFirst ? first : second).orElseThrow(() -> new AccountNotFoundException(senderId));

        // The sender lock makes a concurrent retry wait for the original outcome to commit.
        var existing = transfers.findBySenderIdAndIdempotencyKey(senderId, idempotencyKey);
        if (existing.isPresent()) {
            var original = existing.get();
            if (original.getReceiverId() != receiverId || original.getAmount().compareTo(amount) != 0
                    || !Objects.equals(original.getDeviceId(), request.deviceId())) {
                throw new IdempotencyConflictException();
            }
            return new TransferResult(TransferResponse.from(original), true);
        }

        var receiver = (senderFirst ? second : first).orElseThrow(() -> new AccountNotFoundException(receiverId));
        var now = Instant.now().truncatedTo(ChronoUnit.MICROS);
        var context = accountContext(senderId, request.deviceId(), now);
        var decision = fraudEngine.evaluate(amount, context);
        var failureReason = decision.outcome() == FraudDecision.Outcome.ALLOW
                ? assessTransfer(sender, receiver, amount) : null;
        var status = switch (decision.outcome()) {
            case ALLOW -> failureReason == null ? TransferStatus.COMPLETED : TransferStatus.FAILED;
            case CHALLENGE -> TransferStatus.PENDING;
            case BLOCK -> TransferStatus.BLOCKED;
        };
        if (status == TransferStatus.COMPLETED) {
            sender.debit(amount);
            receiver.credit(amount);
        }

        var transfer = transfers.save(new Transfer(senderId, receiverId, amount, idempotencyKey,
                request.deviceId(), now, status, failureReason, decision));
        return new TransferResult(TransferResponse.from(transfer), false);
    }

    @Transactional(readOnly = true)
    public TransferHistoryResponse history(long accountId, int page, int size) {
        if (!accounts.existsById(accountId)) {
            throw new AccountNotFoundException(accountId);
        }
        var pageable = PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "createdAt", "id"));
        return TransferHistoryResponse.from(transfers.findBySenderIdOrReceiverId(accountId, accountId, pageable));
    }

    private AccountContext accountContext(long senderId, String deviceId, Instant now) {
        var start = now.minus(fraudProperties.velocity().window());
        long recentAttempts = transfers.countBySenderIdAndCreatedAtBetween(senderId, start, now);
        return new AccountContext(recentAttempts, deviceFamiliarity(senderId, deviceId));
    }

    private DeviceFamiliarity deviceFamiliarity(long senderId, String deviceId) {
        if (deviceId == null) {
            return DeviceFamiliarity.UNAVAILABLE;
        }
        if (transfers.existsBySenderIdAndStatusAndDeviceId(senderId, TransferStatus.COMPLETED, deviceId)) {
            return DeviceFamiliarity.KNOWN;
        }
        return transfers.existsBySenderIdAndStatusAndDeviceIdIsNotNull(senderId, TransferStatus.COMPLETED)
                ? DeviceFamiliarity.UNFAMILIAR : DeviceFamiliarity.NO_BASELINE;
    }

    private TransferFailureReason assessTransfer(Account sender, Account receiver, BigDecimal amount) {
        if (!sender.hasFunds(amount)) {
            return TransferFailureReason.INSUFFICIENT_FUNDS;
        }
        if (!receiver.canReceive(amount)) {
            return TransferFailureReason.RECEIVER_BALANCE_LIMIT_EXCEEDED;
        }
        return null;
    }

    record TransferResult(TransferResponse transfer, boolean replayed) {
    }
}
