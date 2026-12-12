package com.fraudarena.security;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
class IdentityController {
    @GetMapping("/api/me")
    Identity identity(Authentication actor) {
        return new Identity(actor.getName(), actor.getAuthorities().stream().map(GrantedAuthority::getAuthority)
                .filter(role -> role.startsWith("ROLE_")).map(role -> role.substring(5)).sorted().toList());
    }

    record Identity(String username, List<String> roles) {}
}
