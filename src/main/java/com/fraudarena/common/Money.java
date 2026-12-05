package com.fraudarena.common;

import java.math.BigDecimal;

public final class Money {

    public static final int INTEGER_DIGITS = 17;
    public static final int SCALE = 2;
    public static final int PRECISION = INTEGER_DIGITS + SCALE;
    public static final BigDecimal MAX_BALANCE = new BigDecimal("99999999999999999.99");

    private Money() {
    }
}
