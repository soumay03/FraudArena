package com.fraudarena.transaction;

import com.fraudarena.common.Money;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;

import java.math.BigDecimal;

public record TransferRequest(
        @NotNull @Positive Long senderId,
        @NotNull @Positive Long receiverId,
        @NotNull @Positive @Digits(integer = Money.INTEGER_DIGITS, fraction = Money.SCALE)
        BigDecimal amount,
        @Pattern(regexp = "[A-Za-z0-9][A-Za-z0-9._:-]{0,99}") String deviceId,
        @Pattern(regexp = "[A-Za-z0-9][A-Za-z0-9_-]{0,19}") String locationCode
) {
}
