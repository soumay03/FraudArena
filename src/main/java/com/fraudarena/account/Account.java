package com.fraudarena.account;

import com.fraudarena.common.Money;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(schema = "fraud_arena", name = "accounts")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Account {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 100)
    private String ownerName;

    @Column(nullable = false, precision = Money.PRECISION, scale = Money.SCALE)
    private BigDecimal balance;

    @Column(length = 100)
    private String ownerPrincipal;

    private UUID simulationId;

    private Instant createdAt;

    Account(String ownerName, BigDecimal openingBalance, String ownerPrincipal, UUID simulationId, Instant createdAt) {
        this.ownerName = ownerName.strip();
        this.balance = openingBalance.setScale(Money.SCALE);
        this.ownerPrincipal = ownerPrincipal;
        this.simulationId = simulationId;
        this.createdAt = createdAt;
    }

    public boolean hasFunds(BigDecimal amount) {
        return balance.compareTo(amount) >= 0;
    }

    public boolean canReceive(BigDecimal amount) {
        return balance.add(amount).compareTo(Money.MAX_BALANCE) <= 0;
    }

    public void debit(BigDecimal amount) {
        balance = balance.subtract(amount);
    }

    public void credit(BigDecimal amount) {
        balance = balance.add(amount);
    }
}
