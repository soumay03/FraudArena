package com.fraudarena.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.preauth.PreAuthenticatedAuthenticationToken;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.IpAddressMatcher;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Locale;
import java.util.Set;

/** Gives the local, single-user dashboard access to simulation workflows. */
final class LocalWorkspaceAccess extends OncePerRequestFilter {
    private static final Set<String> LOCAL_HOSTS = Set.of("localhost", "127.0.0.1", "[::1]", "::1");
    private static final IpAddressMatcher IPV4_LOOPBACK = new IpAddressMatcher("127.0.0.0/8");
    private static final IpAddressMatcher IPV6_LOOPBACK = new IpAddressMatcher("::1");
    private static final PathPatternRequestMatcher SIMULATIONS =
            PathPatternRequestMatcher.withDefaults().matcher("/api/simulations/**");

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !SIMULATIONS.matches(request)
                || !LOCAL_HOSTS.contains(request.getServerName().toLowerCase(Locale.ROOT))
                || !isLoopback(request.getLocalAddr()) || !isLoopback(request.getRemoteAddr())
                || request.getHeader("Forwarded") != null || request.getHeader("X-Forwarded-For") != null;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        if (SecurityContextHolder.getContext().getAuthentication() == null) {
            var context = SecurityContextHolder.createEmptyContext();
            context.setAuthentication(new PreAuthenticatedAuthenticationToken("local-workspace", null,
                    AuthorityUtils.createAuthorityList("ROLE_ADMIN")));
            SecurityContextHolder.setContext(context);
        }
        chain.doFilter(request, response);
    }

    private static boolean isLoopback(String address) {
        return IPV4_LOOPBACK.matches(address) || IPV6_LOOPBACK.matches(address);
    }
}
