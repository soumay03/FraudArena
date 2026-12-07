package com.fraudarena.account;

import com.fraudarena.security.Caller;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Positive;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;

@RestController
@RequestMapping("/api/accounts")
@RequiredArgsConstructor
class AccountController {

    private final AccountService accounts;

    @PostMapping(consumes = "application/json")
    ResponseEntity<AccountResponse> create(@Valid @RequestBody CreateAccountRequest request, Authentication actor) {
        var account = accounts.create(request, Caller.from(actor));
        return ResponseEntity.created(URI.create("/api/accounts/" + account.id())).body(account);
    }

    @GetMapping("/{accountId}")
    AccountResponse get(@PathVariable @Positive long accountId, Authentication actor) {
        return accounts.get(accountId, Caller.from(actor));
    }
}
