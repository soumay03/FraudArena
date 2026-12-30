package com.fraudarena.security;

import io.swagger.v3.oas.annotations.OpenAPIDefinition;
import io.swagger.v3.oas.annotations.info.Info;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.security.SecurityScheme;
import io.swagger.v3.oas.annotations.enums.SecuritySchemeType;
import jakarta.servlet.DispatcherType;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.www.BasicAuthenticationFilter;
import org.springframework.security.web.csrf.CsrfFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;

@Configuration
@OpenAPIDefinition(info = @Info(title = "Fraud Arena", version = "1"),
        security = @SecurityRequirement(name = "basicAuth"))
@SecurityScheme(name = "basicAuth", type = SecuritySchemeType.HTTP, scheme = "basic")
class SecurityConfiguration {

    @Bean
    SecurityFilterChain arenaSecurity(HttpSecurity http, @Value("${arena.security.hosted:false}") boolean hosted) {
        if (!hosted) {
            http.addFilterAfter(new LocalWorkspaceAccess(), BasicAuthenticationFilter.class);
        }
        return http
                .cors(Customizer.withDefaults())
                // JSON writes require a cross-origin preflight. Keep CSRF protection for form and text requests.
                .csrf(csrf -> csrf.requireCsrfProtectionMatcher(request ->
                        CsrfFilter.DEFAULT_CSRF_MATCHER.matches(request) && !isJson(request.getContentType())))
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .requestCache(cache -> cache.disable())
                .logout(logout -> logout.disable())
                .httpBasic(Customizer.withDefaults())
                .authorizeHttpRequests(routes -> {
                    routes.dispatcherTypeMatchers(DispatcherType.ERROR).permitAll();
                    if (hosted) {
                        routes.requestMatchers(HttpMethod.GET, "/", "/index.html")
                                .hasAnyRole("ADMIN", "OPERATOR", "REVIEWER");
                    } else {
                        routes.requestMatchers(HttpMethod.GET, "/", "/index.html").permitAll();
                    }
                    routes.requestMatchers(HttpMethod.GET, "/assets/**", "/arena-icon.svg", "/api/health",
                                    "/actuator/health", "/swagger-ui.html", "/swagger-ui/**", "/v3/api-docs/**",
                                    "/v3/api-docs.yaml").permitAll()
                            .requestMatchers(HttpMethod.POST, "/api/transfers/*/review").hasAnyRole("ADMIN", "REVIEWER")
                            .requestMatchers(HttpMethod.POST, "/api/simulations/*/transfers/*/review")
                            .hasAnyRole("ADMIN", "REVIEWER")
                            .requestMatchers(HttpMethod.POST, "/api/simulations", "/api/simulations/*/commands", "/api/simulations/*/delete",
                                    "/api/simulations/*/settings/**", "/api/simulations/*/transfers/*/verify").hasAnyRole("ADMIN", "OPERATOR")
                            .requestMatchers("/api/simulations/**").hasAnyRole("ADMIN", "OPERATOR", "REVIEWER")
                            .requestMatchers(HttpMethod.POST, "/api/accounts", "/api/transfers", "/api/transfers/*/verify")
                            .hasAnyRole("ADMIN", "USER", "OPERATOR")
                            .requestMatchers("/api/**").authenticated()
                            .anyRequest().denyAll();
                })
                .build();
    }

    @Bean
    BCryptPasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    InMemoryUserDetailsManager users(BCryptPasswordEncoder encoder,
            @Value("${arena.security.hosted:false}") boolean hosted,
            @Value("${arena.security.admin-password}") String admin,
            @Value("${arena.security.operator-password}") String operator,
            @Value("${arena.security.reviewer-password}") String reviewer,
            @Value("${arena.security.user-password}") String user) {
        if (hosted && admin.isBlank()) {
            throw new IllegalArgumentException("FRAUD_ARENA_ADMIN_PASSWORD is required in hosted mode");
        }
        var users = new InMemoryUserDetailsManager();
        add(users, encoder, "admin", admin);
        add(users, encoder, "operator", operator);
        add(users, encoder, "reviewer", reviewer);
        add(users, encoder, "user", user);
        return users;
    }

    @Bean
    UrlBasedCorsConfigurationSource corsConfigurationSource(
            @Value("${arena.security.allowed-origins}") String allowedOrigins) {
        var cors = new CorsConfiguration();
        cors.setAllowedOrigins(Arrays.stream(allowedOrigins.split(","))
                .map(String::strip).filter(origin -> !origin.isEmpty()).toList());
        cors.setAllowedMethods(List.of("GET", "POST", "OPTIONS"));
        cors.setAllowedHeaders(List.of("Authorization", "Content-Type", "Idempotency-Key", "X-Requested-With"));
        cors.setExposedHeaders(List.of("Location"));
        var source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/api/**", cors);
        return source;
    }

    private static void add(InMemoryUserDetailsManager users, BCryptPasswordEncoder encoder, String name,
                            String password) {
        if (password.isEmpty()) {
            return;
        }
        if (password.length() < 12 || password.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new IllegalArgumentException("Invalid password length for the " + name + " principal");
        }
        users.createUser(User.withUsername(name).password(encoder.encode(password))
                .roles(name.toUpperCase(java.util.Locale.ROOT)).build());
    }

    private static boolean isJson(String contentType) {
        if (contentType == null) {
            return false;
        }
        try {
            return MediaType.APPLICATION_JSON.includes(MediaType.parseMediaType(contentType));
        } catch (IllegalArgumentException exception) {
            return false;
        }
    }
}
