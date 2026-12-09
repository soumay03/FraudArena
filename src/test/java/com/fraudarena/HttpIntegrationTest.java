package com.fraudarena;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.web.server.context.WebServerApplicationContext;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;

/** Starts the actual Spring Boot application on a free loopback port for JUnit 5. */
abstract class HttpIntegrationTest {
    private static ConfigurableApplicationContext application;
    static int port;
    static JdbcTemplate jdbc;

    @BeforeAll
    static void startServer() {
        application = new SpringApplicationBuilder(FraudArenaApplication.class)
                .run("--spring.profiles.active=test", "--server.port=0", "--server.address=127.0.0.1");
        port = ((WebServerApplicationContext) application).getWebServer().getPort();
        jdbc = application.getBean(JdbcTemplate.class);
    }

    @AfterAll
    static void stopServer() {
        if (application != null) application.close();
    }
}
