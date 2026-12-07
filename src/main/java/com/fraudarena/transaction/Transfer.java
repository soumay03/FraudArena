package com.fraudarena.transaction;

import com.fraudarena.common.Money;
import com.fraudarena.fraud.FraudDecision;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.BatchSize;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Entity
@Table(schema = "fraud_arena", name = "transfers")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
class Transfer {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private long senderId;

    @Column(nullable = false)
    private long receiverId;

    @Column(nullable = false, precision = Money.PRECISION, scale = Money.SCALE)
    private BigDecimal amount;

    @Column(nullable = false)
    private Instant createdAt;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private TransferStatus status;

    @Enumerated(EnumType.STRING)
    @Column(length = 40)
    private TransferFailureReason failureReason;

    @Column(nullable = false)
    private UUID idempotencyKey;

    @Column(length = 100)
    private String deviceId;

    @Enumerated(EnumType.STRING)
    @Column(length = 16)
    private FraudDecision.Outcome fraudOutcome;

    private Long fraudScore;

    @ElementCollection
    @CollectionTable(schema = "fraud_arena", name = "transfer_rule_hits",
            joinColumns = @JoinColumn(name = "transfer_id", nullable = false))
    @OrderBy("ruleId ASC")
    @BatchSize(size = 32)
    private List<TransferRuleHit> triggeredRules = new ArrayList<>();

    Transfer(long senderId, long receiverId, BigDecimal amount, UUID idempotencyKey,
             String deviceId, Instant createdAt, TransferStatus status, TransferFailureReason failureReason,
             FraudDecision decision) {
        this.senderId = senderId;
        this.receiverId = receiverId;
        this.amount = amount;
        this.idempotencyKey = idempotencyKey;
        this.deviceId = deviceId;
        this.createdAt = createdAt;
        this.status = status;
        this.failureReason = failureReason;
        this.fraudOutcome = decision.outcome();
        this.fraudScore = decision.score();
        decision.triggeredRules().stream().map(TransferRuleHit::new).forEach(triggeredRules::add);
    }

    FraudDecision fraudDecision() {
        if (fraudOutcome == null) {
            return null;
        }
        return new FraudDecision(fraudOutcome, fraudScore,
                triggeredRules.stream().map(TransferRuleHit::toResult).toList());
    }
}
