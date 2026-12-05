package com.fraudarena.transaction;

import com.fraudarena.account.Account;
import com.fraudarena.account.AccountNotFoundException;
import com.fraudarena.account.AccountRepository;
import com.fraudarena.common.Money;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.UUID;

@Service
@RequiredArgsConstructor
class TransferService {

    private final AccountRepository accounts;
    private final TransferRepository transfers;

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
            if (original.getReceiverId() != receiverId || original.getAmount().compareTo(amount) != 0) {
                throw new IdempotencyConflictException();
            }
            return new TransferResult(TransferResponse.from(original), true);
        }

        var receiver = (senderFirst ? second : first).orElseThrow(() -> new AccountNotFoundException(receiverId));
        var failureReason = assessTransfer(sender, receiver, amount);
        if (failureReason == null) {
            sender.debit(amount);
            receiver.credit(amount);
        }

        var transfer = transfers.save(new Transfer(senderId, receiverId, amount, idempotencyKey, failureReason));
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
