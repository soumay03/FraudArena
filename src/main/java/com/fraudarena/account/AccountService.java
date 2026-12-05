package com.fraudarena.account;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
class AccountService {

    private final AccountRepository accounts;

    @Transactional
    public AccountResponse create(CreateAccountRequest request) {
        var account = new Account(request.ownerName(), request.openingBalance());
        return AccountResponse.from(accounts.save(account));
    }

    @Transactional(readOnly = true)
    public AccountResponse get(long id) {
        return accounts.findById(id)
                .map(AccountResponse::from)
                .orElseThrow(() -> new AccountNotFoundException(id));
    }
}
