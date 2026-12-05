package com.fraudarena.account;

import com.fraudarena.common.Money;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

public record CreateAccountRequest(
        @NotBlank @Size(max = 100) String ownerName,
        @NotNull @PositiveOrZero @Digits(integer = Money.INTEGER_DIGITS, fraction = Money.SCALE)
        BigDecimal openingBalance
) {
}
