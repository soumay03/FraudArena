package com.fraudarena;

import com.fraudarena.simulation.SimulationSettings.Profile;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class SimulationTests {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String SESSIONS = "/api/simulations";

    @LocalServerPort
    private int port;

    @Test
    void executesEveryProfileAndReplaysTheSameSeedAcrossIsolatedRuns() throws Exception {
        var operator = client("operator");
        var population = Arrays.stream(Profile.values())
                .map(profile -> Map.of("profile", profile.name(), "count", 1, "frequency", 100)).toList();
        var first = create(operator, 2, population);
        command(operator, first, "START", 200);
        awaitCompletion(operator, first);
        var originalReport = get(operator, first + "/report").body();
        assertThat(originalReport.get("bots")).hasSize(17);
        assertThat(originalReport.get("bots").valueStream().map(bot -> bot.get("metrics").get("attempts").asLong())
                .toList()).allMatch(attempts -> attempts > 0);
        assertThat(originalReport.get("overall").get("truePositives").asLong()).isPositive();
        assertThat(originalReport.get("overall").get("trueNegatives").asLong()).isPositive();
        assertThat(originalReport.get("rules").valueStream().map(rule -> rule.get("ruleId").asString()).toList())
                .contains("CIRCULAR", "COORDINATION", "DORMANCY", "FAILED_ATTEMPTS", "LOCATION", "VELOCITY");

        var reset = command(operator, first, "RESET", 201);
        String second = SESSIONS + "/" + reset.get("id").asString();
        assertThat(reset.get("resetFrom").asString()).isEqualTo(first.substring(SESSIONS.length() + 1));
        assertThat(reset.get("currentTick").asInt()).isZero();
        assertThat(get(operator, second + "/report").body().get("overall").get("attempts").asLong()).isZero();
        command(operator, second, "START", 200);
        awaitCompletion(operator, second);
        var repeatedReport = get(operator, second + "/report").body();
        for (String field : List.of("overall", "bots", "rules")) {
            assertThat(repeatedReport.get(field)).isEqualTo(originalReport.get(field));
        }
        assertThat(firstAccount(operator, second)).isNotEqualTo(firstAccount(operator, first));
        assertThat(get(operator, first + "/report").body()).isEqualTo(originalReport);
    }

    @Test
    void controlsSessionsAndProtectsAccountTransferAndReportScopes() throws Exception {
        var operator = client("operator");
        var admin = client("admin");
        var reviewer = client("reviewer");
        var user = client("user");
        var population = List.of(Map.of("profile", "HIGH_VALUE", "count", 1, "frequency", 100));
        String first = create(operator, 60, population);
        String second = create(admin, 60, population);

        assertThat(get(client(null), SESSIONS).status()).isEqualTo(401);
        assertThat(get(user, first).status()).isEqualTo(403);
        assertThat(get(operator, second).status()).isEqualTo(404);
        assertThat(get(reviewer, first + "/report").status()).isEqualTo(404);
        assertThat(post(reviewer, first + "/commands", Map.of("action", "START")).status()).isEqualTo(403);
        assertThat(post(operator, first + "/commands", Map.of("action", "RESET")).status()).isEqualTo(409);
        assertThat(post(operator, first + "/commands", Map.of("action", "SET_SPEED", "ticksPerSecond", 1)).status())
                .isEqualTo(200);

        command(operator, first, "START", 200);
        command(admin, second, "START", 200);
        command(operator, first, "PAUSE", 200);
        int pausedAt = get(operator, first).body().get("currentTick").asInt();
        Thread.sleep(Duration.ofMillis(1100));
        assertThat(get(operator, first).body().get("currentTick").asInt()).isEqualTo(pausedAt);
        assertThat(get(admin, second).body().get("currentTick").asInt()).isPositive();
        command(operator, first, "RESUME", 200);

        long transferId = awaitPending(reviewer, first);
        command(operator, first, "STOP", 200);
        command(admin, second, "STOP", 200);
        assertThat(get(admin, "/api/accounts/" + firstAccount(operator, first)).status()).isEqualTo(404);
        assertThat(get(admin, "/api/transfers/" + transferId + "/audit").status()).isEqualTo(404);
        assertThat(get(admin, second + "/transfers/" + transferId + "/audit").status()).isEqualTo(404);
        var approval = Map.of("decision", "APPROVE", "reason", "Fictional review");
        assertThat(post(operator, first + "/transfers/" + transferId + "/review", approval).status()).isEqualTo(403);
        assertThat(post(operator, first + "/transfers/" + transferId + "/verify", Map.of("passed", true)).status())
                .isEqualTo(200);
        var reviewed = post(reviewer, first + "/transfers/" + transferId + "/review", approval);
        assertThat(reviewed.status()).isEqualTo(200);
        assertThat(reviewed.body().get("status").asString()).isEqualTo("COMPLETED");
        assertThat(get(reviewer, first + "/transfers/" + transferId + "/audit").body()).hasSize(3);
    }

    @Test
    void deniesTransfersFromOtherPrincipalsAndBlocksCrossOriginWrites() {
        var admin = client("admin");
        var user = client("user");
        var sender = post(admin, "/api/accounts", Map.of("ownerName", "Admin fictional", "openingBalance", 100));
        var receiver = post(user, "/api/accounts", Map.of("ownerName", "User fictional", "openingBalance", 0));
        long senderId = sender.body().get("id").asLong();
        long receiverId = receiver.body().get("id").asLong();
        assertThat(get(user, "/api/accounts/" + senderId + "/transactions").status()).isEqualTo(404);
        assertThat(user.post().uri("/api/transfers").header("Idempotency-Key", UUID.randomUUID().toString())
                .body(Map.of("senderId", senderId, "receiverId", receiverId, "amount", 5))
                .exchange((request, response) -> read(response.getStatusCode().value(), response.bodyTo(String.class)))
                .status()).isEqualTo(404);
        assertThat(user.post().uri("/api/accounts").header("Origin", "https://other.example")
                .body(Map.of("ownerName", "Cross origin", "openingBalance", 5000))
                .exchange((request, response) -> response.getStatusCode().value()).intValue()).isEqualTo(403);
        assertThat(get(user, "/api/accounts/" + receiverId).body().get("balance").decimalValue()).isZero();
        assertThat(get(client(null), "/v3/api-docs").body().get("paths").has(SESSIONS)).isTrue();
    }

    private String create(RestClient client, int ticks, List<? extends Map<String, ?>> population) {
        var response = post(client, SESSIONS, Map.of("name", "Seeded demo", "seed", 42, "difficulty", "NORMAL",
                "ticksPerSecond", 10, "maxTicks", ticks, "population", population));
        assertThat(response.status()).isEqualTo(201);
        return SESSIONS + "/" + response.body().get("id").asString();
    }

    private JsonNode command(RestClient client, String path, String action, int expectedStatus) {
        var result = post(client, path + "/commands", Map.of("action", action));
        assertThat(result.status()).isEqualTo(expectedStatus);
        return result.body();
    }

    private long firstAccount(RestClient client, String path) {
        return get(client, path + "/accounts").body().get(0).get("id").asLong();
    }

    private long awaitPending(RestClient client, String path) throws InterruptedException {
        var deadline = Instant.now().plusSeconds(12);
        while (Instant.now().isBefore(deadline)) {
            var transfers = get(client, path + "/transfers?status=PENDING").body().get("transactions");
            if (!transfers.isEmpty()) {
                return transfers.get(0).get("id").asLong();
            }
            Thread.sleep(Duration.ofMillis(50));
        }
        throw new AssertionError("No challenge was created in " + path);
    }

    private void awaitCompletion(RestClient client, String path) throws InterruptedException {
        var deadline = Instant.now().plusSeconds(20);
        while (Instant.now().isBefore(deadline)) {
            if ("COMPLETED".equals(get(client, path).body().get("status").asString())) {
                return;
            }
            Thread.sleep(Duration.ofMillis(50));
        }
        throw new AssertionError("Simulation stayed at " + get(client, path).body());
    }

    private RestClient client(String user) {
        return RestClient.builder().baseUrl("http://localhost:" + port)
                .defaultHeaders(headers -> {
                    if (user != null) {
                        headers.setBasicAuth(user, "test-" + user + "-password");
                    }
                }).build();
    }

    private ApiResponse post(RestClient client, String path, Map<String, ?> body) {
        return client.post().uri(path).contentType(MediaType.APPLICATION_JSON).body(body)
                .exchange((request, response) -> read(response.getStatusCode().value(), response.bodyTo(String.class)));
    }

    private ApiResponse get(RestClient client, String path) {
        return client.get().uri(path)
                .exchange((request, response) -> read(response.getStatusCode().value(), response.bodyTo(String.class)));
    }

    private ApiResponse read(int status, String body) {
        return new ApiResponse(status, body == null || body.isBlank() ? null : JSON.readTree(body));
    }

    private record ApiResponse(int status, JsonNode body) {
    }
}
