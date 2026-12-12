package com.fraudarena.transaction;

import com.fraudarena.common.Money;
import com.fraudarena.fraud.FraudDecision;
import com.fraudarena.fraud.RiskPolicy;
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

    @Column(length = 20)
    private String locationCode;

    private UUID simulationId;

    private Instant challengeExpiresAt;

    private Instant verifiedAt;

    @Enumerated(EnumType.STRING)
    @Column(length = 16)
    private FraudDecision.Outcome fraudOutcome;

    private Long fraudScore;
    private Long decisionLatencyNanos;
    private Integer challengeThreshold;
    private Integer blockThreshold;

    @ElementCollection
    @CollectionTable(schema = "fraud_arena", name = "transfer_rule_hits",
            joinColumns = @JoinColumn(name = "transfer_id", nullable = false))
    @OrderBy("ruleId ASC")
    @BatchSize(size = 32)
    private List<TransferRuleHit> triggeredRules = new ArrayList<>();

    Transfer(TransferRequest request, UUID idempotencyKey, UUID simulationId, Instant createdAt,
             TransferStatus status, TransferFailureReason failureReason, FraudDecision decision,
             Instant challengeExpiresAt, long decisionLatencyNanos, RiskPolicy policy) {
        this.senderId = request.senderId();
        this.receiverId = request.receiverId();
        this.amount = request.amount().setScale(Money.SCALE);
        this.idempotencyKey = idempotencyKey;
        this.deviceId = request.deviceId();
        this.locationCode = request.locationCode();
        this.simulationId = simulationId;
        this.createdAt = createdAt;
        this.challengeExpiresAt = challengeExpiresAt;
        this.status = status;
        this.failureReason = failureReason;
        this.fraudOutcome = decision.outcome();
        this.fraudScore = decision.score();
        this.decisionLatencyNanos = decisionLatencyNanos;
        this.challengeThreshold = policy.challengeThreshold();
        this.blockThreshold = policy.blockThreshold();
        decision.triggeredRules().stream().map(TransferRuleHit::new).forEach(triggeredRules::add);
    }

    void verify(Instant now) {
        verifiedAt = now;
    }

    void resolve(TransferStatus status, TransferFailureReason failureReason) {
        this.status = status;
        this.failureReason = failureReason;
    }

    FraudDecision fraudDecision() {
        if (fraudOutcome == null) {
            return null;
        }
        return new FraudDecision(fraudOutcome, fraudScore,
                triggeredRules.stream().map(TransferRuleHit::toResult).toList());
    }
}
