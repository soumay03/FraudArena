package com.fraudarena.account;

import com.fraudarena.security.Caller;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class AccountService {

    private final AccountRepository accounts;

    @Transactional
    public AccountResponse create(CreateAccountRequest request, Caller caller) {
        var account = new Account(request.ownerName(), request.openingBalance(), caller.name(), null, Instant.now());
        return AccountResponse.from(accounts.save(account));
    }

    @Transactional
    public long createSimulationAccount(UUID simulationId, String name, BigDecimal openingBalance, Instant createdAt) {
        return accounts.save(new Account(name, openingBalance, null, simulationId, createdAt)).getId();
    }

    public static boolean canAccess(Account account, Caller caller) {
        return account.getSimulationId() == null
                && (caller.admin() || caller.name().equals(account.getOwnerPrincipal()));
    }

    @Transactional(readOnly = true)
    public AccountResponse get(long id, Caller caller) {
        return accounts.findById(id)
                .filter(account -> canAccess(account, caller))
                .map(AccountResponse::from)
                .orElseThrow(() -> new AccountNotFoundException(id));
    }

    @Transactional(readOnly = true)
    public List<AccountResponse> simulationAccounts(UUID simulationId) {
        return accounts.findBySimulationIdOrderById(simulationId).stream().map(AccountResponse::from).toList();
    }
}
