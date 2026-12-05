package com.fraudarena.transaction;

import com.fraudarena.common.Money;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.math.BigDecimal;

public record TransferRequest(
        @NotNull @Positive Long senderId,
        @NotNull @Positive Long receiverId,
        @NotNull @Positive @Digits(integer = Money.INTEGER_DIGITS, fraction = Money.SCALE)
        BigDecimal amount
) {
}
