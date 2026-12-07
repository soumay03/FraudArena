package com.fraudarena.transaction;

import com.fraudarena.account.Account;
import com.fraudarena.fraud.AccountContext;
import com.fraudarena.fraud.AccountContext.DeviceFamiliarity;
import com.fraudarena.fraud.FraudProperties;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;

import static com.fraudarena.transaction.TransferStatus.COMPLETED;
import static com.fraudarena.transaction.TransferStatus.FAILED;

@Component
@RequiredArgsConstructor
class TransferRiskContext {

    private final TransferRepository transfers;
    private final FraudProperties properties;

    AccountContext build(Account sender, TransferRequest request, Instant now) {
        long senderId = sender.getId();
        long receiverId = request.receiverId();
        var sinceYesterday = now.minus(1, ChronoUnit.DAYS);
        var completed = transfers.findTop25BySenderIdAndStatusAndCreatedAtLessThanEqualOrderByCreatedAtDescIdDesc(
                senderId, COMPLETED, now);
        var amounts = completed.stream().map(Transfer::getAmount).sorted().toList();
        var median = amounts.isEmpty() ? BigDecimal.ZERO
                : amounts.get((amounts.size() - 1) / 2).add(amounts.get(amounts.size() / 2))
                        .divide(BigDecimal.valueOf(2));
        boolean unfamiliarHour = completed.size() >= 5 && completed.stream()
                .noneMatch(transfer -> nearbyHour(transfer.getCreatedAt(), now));
        var lastActivity = transfers.lastActivity(senderId, now);
        boolean newCounterparty = !transfers.existsBySenderIdAndReceiverIdAndStatus(senderId, receiverId, COMPLETED);
        var signals = new AccountContext.Signals(
                unfamiliarLocation(senderId, request.locationCode()),
                transfers.countBySenderIdAndStatusAndCreatedAtBetween(senderId, FAILED, now.minusSeconds(900), now),
                transfers.countBySenderIdAndReceiverIdAndAmountAndCreatedAtBetween(senderId, receiverId,
                        request.amount(), now.minusSeconds(120), now),
                newCounterparty ? transfers.receiverSenders(receiverId, COMPLETED, sinceYesterday, now) : 0,
                transfers.closesCycle(senderId, receiverId, sinceYesterday, now),
                request.deviceId() == null ? 0 : transfers.coordinatedSenders(senderId, receiverId, request.deviceId(),
                        now.minusSeconds(300), now),
                sender.getCreatedAt() == null ? Long.MAX_VALUE : daysSince(sender.getCreatedAt(), now),
                daysSince(lastActivity == null ? sender.getCreatedAt() : lastActivity, now),
                completed.size(), median, unfamiliarHour, newCounterparty);
        long recentAttempts = transfers.countBySenderIdAndCreatedAtBetween(senderId,
                now.minus(properties.velocity().window()), now);
        return new AccountContext(recentAttempts, deviceFamiliarity(senderId, request.deviceId()), signals);
    }

    private long daysSince(Instant start, Instant now) {
        return start == null ? 0 : Math.max(0, ChronoUnit.DAYS.between(start, now));
    }

    private boolean nearbyHour(Instant previous, Instant now) {
        int difference = Math.abs(previous.atOffset(ZoneOffset.UTC).getHour() - now.atOffset(ZoneOffset.UTC).getHour());
        return difference <= 1 || difference >= 23;
    }

    private boolean unfamiliarLocation(long senderId, String locationCode) {
        return locationCode != null && !transfers.existsBySenderIdAndStatusAndLocationCode(senderId, COMPLETED, locationCode)
                && transfers.existsBySenderIdAndStatusAndLocationCodeIsNotNull(senderId, COMPLETED);
    }

    private DeviceFamiliarity deviceFamiliarity(long senderId, String deviceId) {
        if (deviceId == null) {
            return DeviceFamiliarity.UNAVAILABLE;
        }
        if (transfers.existsBySenderIdAndStatusAndDeviceId(senderId, COMPLETED, deviceId)) {
            return DeviceFamiliarity.KNOWN;
        }
        return transfers.existsBySenderIdAndStatusAndDeviceIdIsNotNull(senderId, COMPLETED)
                ? DeviceFamiliarity.UNFAMILIAR : DeviceFamiliarity.NO_BASELINE;
    }
}
