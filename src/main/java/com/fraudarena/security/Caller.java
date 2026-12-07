package com.fraudarena.security;

import org.springframework.security.core.Authentication;

public record Caller(String name, boolean admin, boolean reviewer) {

    public static Caller from(Authentication authentication) {
        return new Caller(authentication.getName(), hasRole(authentication, "ROLE_ADMIN"),
                hasRole(authentication, "ROLE_REVIEWER"));
    }

    private static boolean hasRole(Authentication authentication, String role) {
        return authentication.getAuthorities().stream().anyMatch(authority -> role.equals(authority.getAuthority()));
    }
}
