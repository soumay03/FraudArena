package com.fraudarena;

import com.fraudarena.simulation.SimulationSettings.Profile;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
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

class SimulationTests extends HttpIntegrationTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String SESSIONS = "/api/simulations";

    @Test
    void defaultRunProducesOneHundredAttemptsAcrossTheThreeDecisions() throws Exception {
        var operator = client("operator");
        var response = post(operator, SESSIONS, Map.of("name", "Default run", "difficulty", "NORMAL",
                "ticksPerSecond", 20));
        assertThat(response.status()).isEqualTo(201);
        assertThat(response.body().has("seed")).isFalse();
        assertThat(response.body().has("randomKey")).isFalse();
        assertThat(response.body().get("maxTicks").asInt()).isEqualTo(20);
        assertThat(response.body().get("ticksPerSecond").asInt()).isEqualTo(20);
        String path = SESSIONS + "/" + response.body().get("id").asString();
        var settings = get(operator, path + "/settings").body();
        assertThat(settings.get("bots")).hasSize(Profile.values().length);
        assertThat(settings.get("bots").valueStream().filter(bot -> bot.get("enabled").asBoolean())
                .map(bot -> bot.get("profile").asString()).toList())
                .containsExactlyInAnyOrder("HIGH_VALUE", "ACCOUNT_TAKEOVER", "REGULAR_SHOPPER", "HIGH_INCOME", "BUSINESS");

        command(operator, path, "START", 200);
        awaitCompletion(operator, path);
        var overall = get(operator, path + "/report").body().get("overall");
        assertThat(overall.get("attempts").asLong()).isEqualTo(100);
        assertThat(get(operator, path + "/transfers").body().get("totalElements").asLong()).isEqualTo(100);
        for (String decision : List.of("ALLOW", "CHALLENGE", "BLOCK")) {
            long matches = get(operator, path + "/transfers?decision=" + decision).body().get("totalElements").asLong();
            assertThat(matches).isPositive().isEqualTo(overall.get("decisions").path(decision).asLong(0));
        }
    }

    @Test
    void difficultyPresetsApplyToBotLineupsAndDefaults() {
        var operator = client("operator");
        var expectedFraudProfiles = Map.of(
                "EASY", List.of("HIGH_VALUE"),
                "NORMAL", List.of("HIGH_VALUE", "ACCOUNT_TAKEOVER"),
                "HARD", List.of("HIGH_VALUE", "ACCOUNT_TAKEOVER", "STRUCTURING", "COORDINATED"));
        var expectedAttempts = Map.of("EASY", 4, "NORMAL", 5, "HARD", 12);
        for (var preset : expectedFraudProfiles.entrySet()) {
            var difficulty = preset.getKey();
            var created = post(operator, SESSIONS, Map.of("name", difficulty + " run", "difficulty", difficulty,
                    "ticksPerSecond", 2));
            assertThat(created.status()).isEqualTo(201);
            String path = SESSIONS + "/" + created.body().get("id").asString();
            var settings = get(operator, path + "/settings").body();
            var enabled = settings.get("bots").valueStream().filter(bot -> bot.get("enabled").asBoolean()).toList();
            assertThat(enabled.stream().filter(bot -> bot.get("attacker").asBoolean())
                    .map(bot -> bot.get("profile").asString()).toList()).containsExactlyElementsOf(preset.getValue());
            assertThat(enabled.stream().filter(bot -> !bot.get("attacker").asBoolean())).hasSize(3);
            assertThat(settings.get("bots").valueStream().toList()).allSatisfy(bot -> {
                assertThat(bot.get("difficulty").asString()).isEqualTo(difficulty);
                var defaults = settings.get("botDefaults").get(bot.get("slot").asString());
                assertThat(defaults.get("enabled")).isEqualTo(bot.get("enabled"));
                assertThat(defaults.get("difficulty")).isEqualTo(bot.get("difficulty"));
            });
            command(operator, path, "STEP", 200);
            assertThat(get(operator, path + "/report").body().get("overall").get("attempts").asInt())
                    .isEqualTo(expectedAttempts.get(difficulty));
        }
    }

    @Test
    void enforcesTheSpeedCapOnCreateAndSpeedChanges() {
        var operator = client("operator");
        assertThat(post(operator, SESSIONS, Map.of("name", "Too fast", "difficulty", "NORMAL",
                "ticksPerSecond", 21)).status()).isEqualTo(400);
        var path = create(operator, 3, List.of(Map.of("profile", "REGULAR_SHOPPER", "count", 1)));
        assertThat(post(operator, path + "/commands", Map.of("action", "SET_SPEED", "ticksPerSecond", 20))
                .body().get("ticksPerSecond").asInt()).isEqualTo(20);
        assertThat(post(operator, path + "/commands", Map.of("action", "SET_SPEED", "ticksPerSecond", 21)).status())
                .isEqualTo(400);
        var id = UUID.fromString(path.substring(SESSIONS.length() + 1));
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> jdbc.update(
                "update fraud_arena.simulations set ticks_per_second = 21 where id = ?", id))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        assertThat(get(operator, path).body().get("ticksPerSecond").asInt()).isEqualTo(20);
    }

    @Test
    void executesEveryProfileAndReplaysItsActivityAfterReset() throws Exception {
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
        var volume = originalReport.get("volume");
        assertThat(volume).isNotEmpty();
        for (var point : volume) {
            long flagged = point.get("challenged").asLong() + point.get("blocked").asLong();
            assertThat(point.get("flagged").asLong()).isEqualTo(flagged);
            assertThat(point.get("attempts").asLong()).isEqualTo(point.get("allowed").asLong() + flagged);
        }
        var decisions = originalReport.get("overall").get("decisions");
        assertThat(volume.valueStream().mapToLong(point -> point.get("allowed").asLong()).sum())
                .isEqualTo(decisions.path("ALLOW").asLong(0));
        assertThat(volume.valueStream().mapToLong(point -> point.get("challenged").asLong()).sum())
                .isEqualTo(decisions.path("CHALLENGE").asLong(0));
        assertThat(volume.valueStream().mapToLong(point -> point.get("blocked").asLong()).sum())
                .isEqualTo(decisions.path("BLOCK").asLong(0));

        var reset = command(operator, first, "RESET", 201);
        String second = SESSIONS + "/" + reset.get("id").asString();
        assertThat(reset.get("resetFrom").asString()).isEqualTo(first.substring(SESSIONS.length() + 1));
        assertThat(reset.get("currentTick").asInt()).isZero();
        assertThat(get(operator, second + "/report").body().get("overall").get("attempts").asLong()).isZero();
        command(operator, second, "START", 200);
        awaitCompletion(operator, second);
        var repeatedReport = get(operator, second + "/report").body();
        for (var report : List.of(originalReport, repeatedReport)) {
            assertThat(report.get("overall").get("averageDecisionLatencyMs").asDouble()).isPositive();
        }
        assertThat(deterministicResults(repeatedReport)).isEqualTo(deterministicResults(originalReport));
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

        var local = client(null);
        assertThat(get(local, SESSIONS).status()).isEqualTo(200);
        assertThat(get(local, first + "/report").status()).isEqualTo(200);
        assertThat(local.get().uri(SESSIONS).header("X-Forwarded-For", "192.0.2.1")
                .exchange((request, response) -> response.getStatusCode().value()).intValue()).isEqualTo(401);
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
        assertThat(get(client(null), "/api/accounts/" + senderId).status()).isEqualTo(401);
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

    @Test
    void evaluatesFinalDecisionsAndExportsTheSameCommittedLedger() {
        var admin = client("admin");
        var reviewer = client("reviewer");
        String path = create(admin, 2, List.of(
                Map.of("profile", "HIGH_VALUE", "count", 1, "frequency", 100),
                Map.of("profile", "OCCASIONAL_HIGH_VALUE", "count", 1, "frequency", 100, "intensity", 5)));
        var settings = get(admin, path + "/settings").body();
        var weights = new java.util.TreeMap<String, Integer>();
        settings.get("policy").get("weights").propertyNames().forEach(id -> weights.put(id, 0));
        weights.put("AMOUNT", 40);
        assertThat(post(admin, path + "/settings/risk", Map.of("weights", weights, "challengeThreshold", 40,
                "blockThreshold", 70)).status()).isEqualTo(204);

        for (int tick = 0; tick < 2; tick++) {
            command(admin, path, "STEP", 200);
            var pending = get(admin, path + "/transfers?status=PENDING").body().get("transactions");
            assertThat(pending).hasSize(2);
            var before = get(admin, path + "/report").body().get("overall");
            assertThat(before.get("pendingChallenges").asInt()).isEqualTo(2);
            if (tick == 0) {
                assertThat(before.get("detectionAccuracy").isNull()).isTrue();
                assertThat(before.get("fraudLossAmount").decimalValue()).isZero();
            }
            for (var tx : pending) {
                var transferPath = path + "/transfers/" + tx.get("id").asLong();
                assertThat(get(reviewer, transferPath + "/label").status()).isEqualTo(404);
                boolean fraud = get(admin, transferPath + "/label").body().get("syntheticFraud").asBoolean();
                boolean approve = fraud == (tick == 0);
                if (approve) {
                    assertThat(post(admin, transferPath + "/verify", Map.of("passed", true)).body().get("status").asString())
                            .isEqualTo("PENDING");
                }
                var result = post(reviewer, transferPath + "/review", Map.of("decision", approve ? "APPROVE" : "REJECT",
                        "reason", "Tested final outcome"));
                assertThat(result.status()).isEqualTo(200);
                assertThat(result.body().get("status").asString()).isEqualTo(approve ? "COMPLETED" : "REJECTED");
                if (fraud) {
                    var m = get(admin, path + "/report").body().get("overall");
                    assertThat(m.get(approve ? "fraudLossAmount" : "preventedFraudAmount").decimalValue())
                            .isEqualByComparingTo(tx.get("amount").decimalValue());
                }
            }
        }
        var report = get(admin, path + "/report").body();
        var metrics = report.get("overall");
        for (var field : List.of("truePositives", "falseNegatives", "trueNegatives", "falsePositives")) {
            assertThat(metrics.get(field).asInt()).as(field).isOne();
        }
        for (var field : List.of("precision", "recall", "f1Score", "detectionAccuracy", "falsePositiveRate")) {
            assertThat(metrics.get(field).asDouble()).as(field).isEqualTo(0.5);
        }
        assertThat(metrics.get("pendingChallenges").asInt()).isZero();
        assertThat(metrics.get("balancedScore").asDouble()).isEqualTo(50);
        assertThat(metrics.get("latencySamples").asInt()).isEqualTo(4);
        assertThat(report.get("volume")).hasSize(2);
        var rules = report.get("rules").get(0);
        assertThat(rules.get("recall").asDouble()).isOne();
        assertThat(rules.get("falsePositiveRate").asDouble()).isOne();
        var csv = admin.get().uri(path + "/report.csv").retrieve().body(String.class);
        assertThat(csv.lines().toList()).hasSize(5);
        assertThat(csv).contains("synthetic_fraud", "\"true\"", "\"false\"", "\"AMOUNT\"", "\"REJECTED\"");
        var deniedExport = get(reviewer, path + "/report.csv");
        assertThat(deniedExport.status()).isEqualTo(404);
        assertThat(deniedExport.body().get("detail").asString()).isEqualTo("Simulation was not found.");
        assertThat(get(admin, path + "/transfers?decision=CHALLENGE&resolved=true&size=2&page=1").body()
                .get("transactions")).hasSize(2);
    }

    @Test
    void persistsScopedSettingsAndEnforcesPermissionsAndSearchAcrossPages() {
        var operator = client("operator");
        var admin = client("admin");
        var reviewer = client("reviewer");
        String path = create(operator, 3, List.of(Map.of("profile", "HIGH_VALUE", "count", 1, "frequency", 100)));
        String other = create(admin, 1, List.of(Map.of("profile", "REGULAR_SHOPPER", "count", 1, "frequency", 100)));
        var disabled = Map.of("enabled", false, "intensity", 2, "frequency", 100, "difficulty", "HARD");
        var enabled = Map.of("enabled", true, "intensity", 2, "frequency", 100, "difficulty", "HARD");
        assertThat(get(client(null), "/api/me").status()).isEqualTo(401);
        assertThat(get(reviewer, "/api/me").body().get("roles").get(0).asString()).isEqualTo("REVIEWER");
        assertThat(post(reviewer, path + "/settings/bots/0", disabled).status()).isEqualTo(403);
        assertThat(post(operator, other + "/settings/bots/0", disabled).status()).isEqualTo(404);
        assertThat(post(operator, path + "/settings/bots/3", disabled).status()).isEqualTo(404);
        assertThat(post(operator, path + "/settings/bots/0", disabled).status()).isEqualTo(204);
        command(operator, path, "STEP", 200);
        assertThat(get(operator, path + "/report").body().get("overall").get("attempts").asInt()).isZero();
        assertThat(post(operator, path + "/settings/bots/0", enabled).status()).isEqualTo(204);
        var policy = Map.of("weights", Map.of("UNKNOWN", 5), "challengeThreshold", 40, "blockThreshold", 70);
        assertThat(post(operator, path + "/settings/risk", policy).status()).isEqualTo(400);
        assertThat(post(reviewer, path + "/settings/risk", policy).status()).isEqualTo(403);
        var weights = new java.util.TreeMap<String, Integer>();
        get(operator, path + "/settings").body().get("policy").get("weights").propertyNames().forEach(id -> weights.put(id, 0));
        weights.put("AMOUNT", 85);
        var effective = Map.of("weights", weights, "challengeThreshold", 45, "blockThreshold", 80);
        assertThat(post(operator, path + "/settings/risk", effective).status()).isEqualTo(204);
        command(operator, path, "STEP", 200);
        var page = get(operator, path + "/transfers?flagged=true&search=virtual-device-0&size=1").body();
        var tx = page.get("transactions").get(0);
        assertThat(tx.get("fraudDecision").get("score").asInt()).isEqualTo(85);
        assertThat(tx.get("status").asString()).isEqualTo("BLOCKED");
        assertThat(tx.get("challengeThreshold").asInt()).isEqualTo(45);
        assertThat(get(admin, other + "/transfers/" + tx.get("id").asLong()).status()).isEqualTo(404);
        assertThat(get(admin, other + "/transfers?relatedTo=" + tx.get("id").asLong()).status()).isEqualTo(404);
        assertThat(get(operator, path + "/transfers?accountId=" + tx.get("senderId").asLong()).body().get("totalElements").asInt()).isOne();
        assertThat(get(operator, path + "/transfers?search=Fictional").body().get("totalElements").asInt()).isOne();
        assertThat(get(operator, path + "/transfers?search=absent").body().get("totalElements").asInt()).isZero();
        assertThat(post(operator, path + "/settings/bots/0", disabled).status()).isEqualTo(204);
        command(operator, path, "STOP", 200);
        assertThat(post(operator, path + "/settings/bots/0", enabled).status()).isEqualTo(409);
        var reset = command(operator, path, "RESET", 201);
        var copy = get(operator, SESSIONS + "/" + reset.get("id").asString() + "/settings").body();
        assertThat(copy.get("policy").get("weights").get("AMOUNT").asInt()).isEqualTo(85);
        assertThat(copy.get("bots").get(0).get("enabled").asBoolean()).isFalse();
        assertThat(copy.get("bots").get(0).get("attacker").asBoolean()).isTrue();
    }

    @Test
    void deletesOwnedSessionDataWhileKeepingResetRuns() {
        var operator = client("operator");
        var population = List.of(Map.of("profile", "HIGH_VALUE", "count", 1, "frequency", 100));
        String path = create(operator, 1, population);
        command(operator, path, "STEP", 200);
        var reset = command(operator, path, "RESET", 201);
        String resetPath = SESSIONS + "/" + reset.get("id").asString();
        var id = UUID.fromString(path.substring(SESSIONS.length() + 1));
        var tx = get(operator, path + "/transfers").body().get("transactions").get(0);
        long transfer = tx.get("id").asLong();
        assertThat(tx.get("fraudDecision").get("triggeredRules")).isNotEmpty();
        assertThat(get(operator, path + "/transfers/" + transfer + "/audit").body()).isNotEmpty();

        String other = create(client("admin"), 1, population);
        assertThat(post(operator, other + "/delete", Map.of()).status()).isEqualTo(404);
        assertThat(post(client("reviewer"), path + "/delete", Map.of()).status()).isEqualTo(403);
        assertThat(post(operator, path + "/delete", Map.of()).status()).isEqualTo(204);
        assertThat(post(operator, path + "/delete", Map.of()).status()).isEqualTo(404);
        assertThat(get(operator, path + "/report").status()).isEqualTo(404);
        assertThat(get(operator, SESSIONS).body().get("simulations").valueStream()
                .map(session -> session.get("id").asString()).toList()).doesNotContain(id.toString());
        for (var table : List.of("accounts", "transfers", "simulation_attempts", "simulation_bots",
                "simulation_wallets", "simulation_rule_weights")) {
            assertThat(jdbc.queryForObject("select count(*) from fraud_arena." + table + " where simulation_id = ?",
                    Long.class, id)).as(table).isZero();
        }
        for (var table : List.of("transfer_audit", "transfer_rule_hits")) {
            assertThat(jdbc.queryForObject("select count(*) from fraud_arena." + table + " where transfer_id = ?",
                    Long.class, transfer)).as(table).isZero();
        }
        assertThat(get(operator, resetPath).body().get("resetFrom").isNull()).isTrue();
        command(operator, resetPath, "STEP", 200);
        assertThat(get(operator, resetPath + "/report").body().get("overall").get("attempts").asInt()).isOne();
        assertThat(get(client("admin"), other).status()).isEqualTo(200);
    }

    @Test
    void appliesBotChangesAtomicallyAndReturnsDefaultsForCurrentSlots() {
        var operator = client("operator");
        String path = create(operator, 10, List.of(
                Map.of("profile", "HIGH_VALUE", "count", 1, "frequency", 100),
                Map.of("profile", "REGULAR_SHOPPER", "count", 1)));
        String endpoint = path + "/settings/bots";
        var before = get(operator, path + "/settings").body();
        var first = Map.of("slot", 0, "settings", Map.of("enabled", true, "intensity", 2, "frequency", 50, "difficulty", "HARD"));
        var secondSettings = Map.of("enabled", false, "intensity", 1, "frequency", 20, "difficulty", "EASY");
        var second = Map.of("slot", 1, "settings", secondSettings);
        assertThat(post(client("reviewer"), endpoint, Map.of("bots", List.of(first, second))).status()).isEqualTo(403);
        assertThat(post(operator, endpoint, Map.of("bots", List.of(first, Map.of("slot", 2, "settings", secondSettings))))
                .status()).isEqualTo(404);
        assertThat(post(operator, endpoint, Map.of("bots", List.of(first, first))).status()).isEqualTo(400);
        assertThat(post(operator, endpoint, Map.of("bots", List.of(first, Map.of("slot", 1, "settings", Map.of()))))
                .status()).isEqualTo(400);
        assertThat(get(operator, path + "/settings").body()).isEqualTo(before);
        assertThat(post(operator, endpoint, Map.of("bots", List.of(first, second))).status()).isEqualTo(204);
        var saved = get(operator, path + "/settings").body();
        assertThat(saved.get("bots").get(0).get("frequency").asInt()).isEqualTo(50);
        assertThat(saved.get("bots").get(1).get("enabled").asBoolean()).isFalse();
        assertThat(saved.get("botDefaults").get("0").get("frequency").asInt()).isEqualTo(15);
        assertThat(saved.get("botDefaults").get("1").get("difficulty").asString()).isEqualTo("NORMAL");
        command(operator, path, "STOP", 200);
        assertThat(post(operator, endpoint, Map.of("bots", List.of(first, second))).status()).isEqualTo(409);
    }

    @Test
    void databaseRejectsCrossSessionLinksAndInvalidDecisionMeasurements() {
        var admin = client("admin");
        var population = List.of(Map.of("profile", "REGULAR_SHOPPER", "count", 1, "frequency", 100));
        String first = create(admin, 1, population);
        String other = create(admin, 1, population);
        command(admin, first, "STEP", 200);
        var tx = get(admin, first + "/transfers").body().get("transactions").get(0);
        long id = tx.get("id").asLong();
        long foreignAccount = firstAccount(admin, other);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> jdbc.update(
                "update fraud_arena.transfers set receiver_id=? where id=?", foreignAccount, id))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> jdbc.update(
                "update fraud_arena.transfers set decision_latency_nanos=-1 where id=?", id))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        assertThat(get(admin, first + "/transfers/" + id).body()).isEqualTo(tx);
    }

    private JsonNode deterministicResults(JsonNode report) {
        // Timings and session IDs vary across otherwise identical runs.
        var copy = (tools.jackson.databind.node.ObjectNode) report.deepCopy();
        copy.remove("simulationId");
        ((tools.jackson.databind.node.ObjectNode) copy.get("overall")).remove("averageDecisionLatencyMs");
        copy.get("bots").forEach(bot ->
                ((tools.jackson.databind.node.ObjectNode) bot.get("metrics")).remove("averageDecisionLatencyMs"));
        return copy;
    }

    private String create(RestClient client, int ticks, List<? extends Map<String, ?>> population) {
        var response = post(client, SESSIONS, Map.of("name", "Simulation demo", "difficulty", "NORMAL",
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
