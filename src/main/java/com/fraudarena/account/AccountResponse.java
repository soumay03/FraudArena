package com.fraudarena.account;

import java.math.BigDecimal;

public record AccountResponse(long id, String ownerName, BigDecimal balance) {

    static AccountResponse from(Account account) {
        return new AccountResponse(account.getId(), account.getOwnerName(), account.getBalance());
    }
}
