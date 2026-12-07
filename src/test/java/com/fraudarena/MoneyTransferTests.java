package com.fraudarena;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class MoneyTransferTests {

    private static final JsonMapper JSON = JsonMapper.builder()
            .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
            .build();

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcTemplate jdbc;

    private RestClient client;

    @BeforeEach
    void setUpClient() {
        client = RestClient.builder().baseUrl("http://localhost:" + port)
                .defaultHeaders(headers -> headers.setBasicAuth("admin", "test-admin-password")).build();
    }

    @Test
    void transfersMoneyAndPersistsHistoryForBothAccounts() {
        long sender = createAccount("Sender", "100.00");
        long receiver = createAccount("Receiver", "20.00");

        var result = transfer(sender, receiver, "35.75", UUID.randomUUID());

        assertThat(result.status()).isEqualTo(201);
        var body = result.body();
        assertThat(body.get("status").asString()).isEqualTo("COMPLETED");
        assertFraud(body, "ALLOW", 0);
        assertThat(body.get("senderId").asLong()).isEqualTo(sender);
        assertThat(body.get("receiverId").asLong()).isEqualTo(receiver);
        assertThat(body.get("amount").decimalValue()).isEqualByComparingTo("35.75");
        assertThat(Instant.parse(body.get("createdAt").asString())).isBeforeOrEqualTo(Instant.now());
        assertBalance(sender, "64.25");
        assertBalance(receiver, "55.75");

        for (long accountId : List.of(sender, receiver)) {
            var history = history(accountId);
            assertThat(history.get("totalElements").asInt()).isEqualTo(1);
            assertThat(history.get("transactions").get(0)).isEqualTo(body);
        }
    }

    @Test
    void persistsDeclineAndReplaysItAfterSenderReceivesFunds() {
        long sender = createAccount("Low balance", "5.00");
        long receiver = createAccount("Other account", "60.00");
        UUID key = UUID.randomUUID();

        var result = transfer(sender, receiver, "10.00", key);

        assertThat(result.status()).isEqualTo(409);
        assertThat(result.body().get("status").asString()).isEqualTo("FAILED");
        assertThat(result.body().get("failureReason").asString()).isEqualTo("INSUFFICIENT_FUNDS");
        assertFraud(result.body(), "ALLOW", 0);
        assertBalance(sender, "5.00");
        assertBalance(receiver, "60.00");
        assertThat(history(sender).get("transactions").get(0)).isEqualTo(result.body());

        assertThat(transfer(receiver, sender, "20.00", UUID.randomUUID()).status()).isEqualTo(201);
        var replay = transfer(sender, receiver, "10.00", key);
        assertThat(replay.status()).isEqualTo(409);
        assertThat(replay.body()).isEqualTo(result.body());
        assertBalance(sender, "25.00");
        assertBalance(receiver, "40.00");

        var page = get("/api/accounts/" + sender + "/transactions?page=1&size=1").body();
        assertThat(page.get("totalElements").asInt()).isEqualTo(2);
        assertThat(page.get("totalPages").asInt()).isEqualTo(2);
        assertThat(page.get("transactions").get(0)).isEqualTo(result.body());
    }

    @Test
    void rejectsSelfTransfersAndMissingAccountsWithoutRecordingHistory() {
        long sender = createAccount("Existing account", "25.00");
        long missing = Long.MAX_VALUE;

        var selfTransfer = transfer(sender, sender, "10.00", UUID.randomUUID());
        assertThat(selfTransfer.status()).isEqualTo(400);
        assertThat(selfTransfer.body().get("code").asString()).isEqualTo("SELF_TRANSFER");
        var missingReceiver = transfer(sender, missing, "10.00", UUID.randomUUID());
        assertThat(missingReceiver.status()).isEqualTo(404);
        assertThat(missingReceiver.body().get("code").asString()).isEqualTo("ACCOUNT_NOT_FOUND");
        assertThat(transfer(missing, sender, "10.00", UUID.randomUUID()).status()).isEqualTo(404);
        assertThat(get("/api/accounts/" + missing).status()).isEqualTo(404);
        assertThat(get("/api/accounts/" + missing + "/transactions").status()).isEqualTo(404);
        assertBalance(sender, "25.00");
        assertThat(history(sender).get("totalElements").asInt()).isZero();
    }

    @Test
    void validatesAccountsAmountsIdsAndIdempotencyHeader() {
        long sender = createAccount("Validation sender", "100.00");
        long receiver = createAccount("Validation receiver", "0.00");
        var account = postAccount(" ", new BigDecimal("-0.01"));
        assertThat(account.status()).isEqualTo(400);
        assertThat(account.body().get("code").asString()).isEqualTo("VALIDATION_FAILED");
        assertThat(account.body().get("errors").size()).isEqualTo(2);

        for (String amount : List.of("0", "-1", "1.001", "100000000000000000.00")) {
            var result = transfer(sender, receiver, amount, UUID.randomUUID());
            assertThat(result.status()).isEqualTo(400);
            assertThat(result.body().get("code").asString()).isEqualTo("VALIDATION_FAILED");
        }

        var validBody = requestBody(sender, receiver, "10.00");
        assertThat(postTransfer(validBody, null).status()).isEqualTo(400);
        assertThat(postTransfer(validBody, "not-a-uuid").status()).isEqualTo(400);
        var fractionalId = Map.<String, Object>of("senderId", sender + 0.5, "receiverId", receiver, "amount", 10);
        assertThat(postTransfer(fractionalId, UUID.randomUUID().toString()).status()).isEqualTo(400);
        assertThat(transfer(sender, receiver, "10.00", UUID.randomUUID(), "invalid device id").status())
                .isEqualTo(400);
        assertThat(get("/api/accounts/0").status()).isEqualTo(400);
        assertThat(get("/api/accounts/" + sender + "/transactions?size=101").status()).isEqualTo(400);
        assertThat(history(sender).get("totalElements").asInt()).isZero();
    }

    @Test
    void replaysCompletedTransferAndRejectsKeyReuseWithDifferentDetails() {
        long sender = createAccount("Replay sender", "10.00");
        long receiver = createAccount("Replay receiver", "10.00");
        long differentReceiver = createAccount("Different receiver", "0.00");
        UUID key = UUID.randomUUID();

        var original = transfer(sender, receiver, "10", key);
        var replay = transfer(sender, receiver, "10.00", key);
        var differentAmount = transfer(sender, receiver, "2.00", key);
        var differentDestination = transfer(sender, differentReceiver, "10.00", key);

        assertThat(original.status()).isEqualTo(201);
        assertThat(replay.status()).isEqualTo(200);
        assertThat(replay.body()).isEqualTo(original.body());
        for (var conflict : List.of(differentAmount, differentDestination)) {
            assertThat(conflict.status()).isEqualTo(409);
            assertThat(conflict.body().get("code").asString()).isEqualTo("IDEMPOTENCY_KEY_CONFLICT");
        }
        assertBalance(sender, "0.00");
        assertBalance(receiver, "20.00");
        assertBalance(differentReceiver, "0.00");
        assertThat(history(sender).get("totalElements").asInt()).isEqualTo(1);
        assertThat(transfer(receiver, sender, "10.00", key).status()).isEqualTo(201);
    }

    @Test
    void preventsConcurrentTransfersFromOverdrawingOneAccount() throws Exception {
        long sender = createAccount("Contended sender", "100.00");
        long receiver = createAccount("Receiver one", "0.00");
        long otherReceiver = createAccount("Receiver two", "0.00");

        var results = concurrently(
                () -> transfer(sender, receiver, "80.00", UUID.randomUUID()),
                () -> transfer(sender, otherReceiver, "80.00", UUID.randomUUID()));

        assertThat(results).extracting(ApiResponse::status).containsExactlyInAnyOrder(201, 409);
        assertBalance(sender, "20.00");
        assertThat(balance(receiver).add(balance(otherReceiver))).isEqualByComparingTo("80.00");
        assertThat(history(sender).get("totalElements").asInt()).isEqualTo(2);
    }

    @Test
    void processesConcurrentDuplicateRequestsOnlyOnce() throws Exception {
        long sender = createAccount("Duplicate sender", "100.00");
        long receiver = createAccount("Duplicate receiver", "0.00");
        UUID key = UUID.randomUUID();

        var results = concurrently(
                () -> transfer(sender, receiver, "30.00", key),
                () -> transfer(sender, receiver, "30.00", key));

        assertThat(results).extracting(ApiResponse::status).containsExactlyInAnyOrder(201, 200);
        assertThat(results.get(0).body()).isEqualTo(results.get(1).body());
        assertBalance(sender, "70.00");
        assertBalance(receiver, "30.00");
        assertThat(history(sender).get("totalElements").asInt()).isEqualTo(1);
    }

    @Test
    void locksAccountsInSameOrderForOppositeTransfers() throws Exception {
        long first = createAccount("First account", "100.00");
        long second = createAccount("Second account", "100.00");

        var results = concurrently(
                () -> transfer(first, second, "40.00", UUID.randomUUID()),
                () -> transfer(second, first, "30.00", UUID.randomUUID()));

        assertThat(results).extracting(ApiResponse::status).containsExactly(201, 201);
        assertBalance(first, "90.00");
        assertBalance(second, "110.00");
    }

    @Test
    void rejectsCreditBeyondDatabasePrecisionWithoutDebitingSender() {
        long sender = createAccount("Funded account", "1.00");
        long receiver = createAccount("Full account", "99999999999999999.99");

        var result = transfer(sender, receiver, "0.01", UUID.randomUUID());

        assertThat(result.status()).isEqualTo(409);
        assertThat(result.body().get("failureReason").asString()).isEqualTo("RECEIVER_BALANCE_LIMIT_EXCEEDED");
        assertBalance(sender, "1.00");
        assertBalance(receiver, "99999999999999999.99");
    }

    @Test
    void databaseFailureRollsBackBalancesAndHistoryAndAllowsRetry() {
        long sender = createAccount("Rollback sender", "100.00");
        long receiver = createAccount("Rollback receiver", "0.00");
        UUID key = UUID.randomUUID();
        jdbc.execute("""
                ALTER TABLE fraud_arena.accounts ADD CONSTRAINT test_receiver_credit_rejected
                CHECK (id <> %d OR balance = 0)
                """.formatted(receiver));

        try {
            assertThat(transfer(sender, receiver, "40.00", key).status()).isEqualTo(500);
            assertBalance(sender, "100.00");
            assertBalance(receiver, "0.00");
            assertThat(history(sender).get("totalElements").asInt()).isZero();
        } finally {
            jdbc.execute("ALTER TABLE fraud_arena.accounts DROP CONSTRAINT test_receiver_credit_rejected");
        }

        assertThat(transfer(sender, receiver, "40.00", key).status()).isEqualTo(201);
        assertBalance(sender, "60.00");
        assertBalance(receiver, "40.00");
    }

    @Test
    void concurrentChallengeRetriesKeepOriginalDecisionWhenDeviceHistoryChanges() throws Exception {
        long sender = createAccount("Amount sender", "30000.00");
        long receiver = createAccount("Amount receiver", "0.00");
        UUID key = UUID.randomUUID();

        var results = concurrently(
                () -> transfer(sender, receiver, "10000.00", key, "pending-device"),
                () -> transfer(sender, receiver, "10000.00", key, "pending-device"));

        assertThat(results).extracting(ApiResponse::status).containsExactly(202, 202);
        var pending = results.getFirst().body();
        assertThat(results.getLast().body()).isEqualTo(pending);
        assertThat(pending.get("status").asString()).isEqualTo("PENDING");
        assertFraud(pending, "CHALLENGE", 40, "AMOUNT");
        assertBalance(sender, "30000.00");
        assertBalance(receiver, "0.00");
        assertThat(history(sender).get("totalElements").asInt()).isEqualTo(1);

        var completed = transfer(sender, receiver, "1.00", UUID.randomUUID(), "first-completed-device");
        assertThat(completed.status()).isEqualTo(201);
        assertFraud(completed.body(), "ALLOW", 0);

        var replay = transfer(sender, receiver, "10000.00", key, "pending-device");
        assertThat(replay.status()).isEqualTo(202);
        assertThat(replay.body()).isEqualTo(pending);
        var conflict = transfer(sender, receiver, "10000.00", key, "first-completed-device");
        assertThat(conflict.status()).isEqualTo(409);
        assertThat(conflict.body().get("code").asString()).isEqualTo("IDEMPOTENCY_KEY_CONFLICT");
        assertThat(history(sender).get("transactions").get(1)).isEqualTo(pending);
        assertBalance(sender, "29999.00");
        assertBalance(receiver, "1.00");
    }

    @Test
    void unfamiliarDeviceCombinesWithAmountToBlockAndPersistsBothReasons() {
        long sender = createAccount("Device sender", "30000.00");
        long receiver = createAccount("Device receiver", "0.00");
        assertThat(transfer(sender, receiver, "5.00", UUID.randomUUID(), "phone-a").status()).isEqualTo(201);
        assertThat(transfer(sender, receiver, "5.00", UUID.randomUUID(), "phone-a").status()).isEqualTo(201);

        var unfamiliarDevice = transfer(sender, receiver, "5.00", UUID.randomUUID(), "phone-b");
        assertThat(unfamiliarDevice.status()).isEqualTo(201);
        assertFraud(unfamiliarDevice.body(), "ALLOW", 30, "DEVICE");

        var key = UUID.randomUUID();
        var blocked = transfer(sender, receiver, "10000.00", key, "phone-c");
        var replay = transfer(sender, receiver, "10000.00", key, "phone-c");

        assertThat(blocked.status()).isEqualTo(403);
        assertThat(blocked.body().get("status").asString()).isEqualTo("BLOCKED");
        assertFraud(blocked.body(), "BLOCK", 95, "AMOUNT", "DEVICE", "SPENDING");
        assertThat(replay).isEqualTo(blocked);
        assertBalance(sender, "29985.00");
        assertBalance(receiver, "15.00");
        var history = history(receiver);
        assertThat(history.get("totalElements").asInt()).isEqualTo(4);
        assertThat(history.get("transactions").get(0)).isEqualTo(blocked.body());
        assertThat(jdbc.queryForList("""
                SELECT points FROM fraud_arena.transfer_rule_hits WHERE transfer_id = ? ORDER BY rule_id
                """, Integer.class, blocked.body().get("id").asLong())).containsExactly(40, 30, 25);
    }

    @Test
    void countsDeclinesAndSerializesConcurrentAttemptsAtTheVelocityBoundary() throws Exception {
        long sender = createAccount("Frequent sender", "100.00");
        long receiver = createAccount("Frequent receiver", "0.00");
        assertThat(transfer(sender, receiver, "101.00", UUID.randomUUID()).status()).isEqualTo(409);
        for (int attempt = 0; attempt < 3; attempt++) {
            assertThat(transfer(sender, receiver, "1.00", UUID.randomUUID()).status()).isEqualTo(201);
        }

        var results = concurrently(
                () -> transfer(sender, receiver, "1.00", UUID.randomUUID()),
                () -> transfer(sender, receiver, "1.00", UUID.randomUUID()));

        assertThat(results).extracting(ApiResponse::status).containsExactlyInAnyOrder(201, 202);
        var pending = results.stream().filter(result -> result.status() == 202).findFirst().orElseThrow();
        assertFraud(pending.body(), "CHALLENGE", 50, "VELOCITY");
        assertBalance(sender, "96.00");
        assertBalance(receiver, "4.00");
        assertThat(history(sender).get("totalElements").asInt()).isEqualTo(6);
    }

    @Test
    void velocityIgnoresIncomingAndOlderOutgoingTransfers() {
        long sender = createAccount("Window sender", "50.00");
        long receiver = createAccount("Window receiver", "50.00");
        var old = transfer(sender, receiver, "1.00", UUID.randomUUID());
        jdbc.update("UPDATE fraud_arena.transfers SET created_at = ? WHERE id = ?",
                Timestamp.from(Instant.now().minus(6, ChronoUnit.MINUTES)), old.body().get("id").asLong());
        assertThat(transfer(receiver, sender, "1.00", UUID.randomUUID()).status()).isEqualTo(201);

        for (int attempt = 0; attempt < 5; attempt++) {
            var result = transfer(sender, receiver, "1.00", UUID.randomUUID());
            assertThat(result.status()).isEqualTo(201);
            assertFraud(result.body(), "ALLOW", 0);
        }
        var result = transfer(sender, receiver, "1.00", UUID.randomUUID());
        assertThat(result.status()).isEqualTo(202);
        assertFraud(result.body(), "CHALLENGE", 50, "VELOCITY");
    }

    @Test
    void replaysLegacyTransfersWithoutScoringOrMovingMoneyAgain() {
        long sender = createAccount("Legacy sender", "80.00");
        long receiver = createAccount("Legacy receiver", "20.00");
        var key = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO fraud_arena.transfers
                    (sender_id, receiver_id, amount, created_at, status, idempotency_key)
                VALUES (?, ?, 20, CURRENT_TIMESTAMP, 'COMPLETED', ?)
                """, sender, receiver, key);

        var result = transfer(sender, receiver, "20.00", key);

        assertThat(result.status()).isEqualTo(200);
        assertThat(result.body().get("fraudDecision").isNull()).isTrue();
        assertThat(history(sender).get("transactions").get(0)).isEqualTo(result.body());
        assertBalance(sender, "80.00");
        assertBalance(receiver, "20.00");
    }

    @Test
    void requiresVerificationAndSettlesConcurrentApprovalsExactlyOnce() throws Exception {
        long sender = createAccount("Review sender", "30000.00");
        long receiver = createAccount("Review receiver", "0.00");
        var key = UUID.randomUUID();
        long id = transfer(sender, receiver, "10000.00", key).body().get("id").asLong();
        String reviewPath = "/api/transfers/" + id + "/review";
        var approval = Map.of("decision", "APPROVE", "reason", "Fictional customer verified");

        assertThat(post(reviewPath, approval).status()).isEqualTo(409);
        assertThat(post("/api/transfers/" + id + "/verify", Map.of("passed", true)).status()).isEqualTo(200);
        var approvals = concurrently(() -> post(reviewPath, approval), () -> post(reviewPath, approval));
        assertThat(approvals).extracting(ApiResponse::status).containsExactlyInAnyOrder(200, 409);
        var replay = transfer(sender, receiver, "10000.00", key);
        assertThat(replay.body().get("status").asString()).isEqualTo("COMPLETED");
        assertFraud(replay.body(), "CHALLENGE", 40, "AMOUNT");
        assertBalance(sender, "20000.00");
        assertBalance(receiver, "10000.00");
        assertThat(jdbc.queryForList("SELECT action FROM fraud_arena.transfer_audit WHERE transfer_id = ? ORDER BY id",
                String.class, id)).containsExactly("ASSESSED", "VERIFIED", "REVIEW_APPROVED");
    }

    @Test
    void revalidatesFundsAtApprovalAndNeverSettlesExpiredOrRejectedChallenges() {
        long sender = createAccount("Unreserved sender", "15000.00");
        long receiver = createAccount("Unreserved receiver", "0.00");
        long pending = transfer(sender, receiver, "10000.00", UUID.randomUUID()).body().get("id").asLong();
        long rejected = transfer(sender, receiver, "10010.00", UUID.randomUUID()).body().get("id").asLong();
        long expired = transfer(sender, receiver, "10020.00", UUID.randomUUID()).body().get("id").asLong();
        assertThat(transfer(sender, receiver, "7000.00", UUID.randomUUID()).status()).isEqualTo(201);
        assertThat(post("/api/transfers/" + pending + "/verify", Map.of("passed", true)).status()).isEqualTo(200);
        var failure = post("/api/transfers/" + pending + "/review", Map.of("decision", "APPROVE", "reason", "Checked"));
        assertThat(failure.body().get("status").asString()).isEqualTo("FAILED");
        assertThat(failure.body().get("failureReason").asString()).isEqualTo("INSUFFICIENT_FUNDS");

        var rejection = post("/api/transfers/" + rejected + "/review",
                Map.of("decision", "REJECT", "reason", "Fictional verification failed"));
        assertThat(rejection.body().get("status").asString()).isEqualTo("REJECTED");
        jdbc.update("UPDATE fraud_arena.transfers SET challenge_expires_at = ? WHERE id = ?",
                Timestamp.from(Instant.now().minusSeconds(1)), expired);
        var expiry = post("/api/transfers/" + expired + "/verify", Map.of("passed", true));
        assertThat(expiry.status()).isIn(200, 409);
        assertThat(jdbc.queryForObject("SELECT status FROM fraud_arena.transfers WHERE id = ?", String.class, expired))
                .isEqualTo("EXPIRED");
        assertBalance(sender, "8000.00");
        assertBalance(receiver, "7000.00");
    }

    private ApiResponse post(String path, Map<String, ?> body) {
        return client.post().uri(path).body(body).exchange((request, response) ->
                new ApiResponse(response.getStatusCode().value(), JSON.readTree(response.bodyTo(String.class))));
    }

    private void assertFraud(JsonNode body, String outcome, int score, String... triggeredRules) {
        var decision = body.get("fraudDecision");
        assertThat(decision.get("outcome").asString()).isEqualTo(outcome);
        assertThat(decision.get("score").asInt()).isEqualTo(score);
        assertThat(decision.get("triggeredRules")).hasSize(triggeredRules.length);
        for (int index = 0; index < triggeredRules.length; index++) {
            var hit = decision.get("triggeredRules").get(index);
            assertThat(hit.get("ruleId").asString()).isEqualTo(triggeredRules[index]);
            assertThat(hit.get("points").asInt()).isPositive();
            assertThat(hit.get("explanation").asString()).isNotBlank();
        }
    }

    private long createAccount(String name, String openingBalance) {
        var result = postAccount(name, new BigDecimal(openingBalance));
        assertThat(result.status()).isEqualTo(201);
        return result.body().get("id").asLong();
    }

    private ApiResponse postAccount(String name, BigDecimal openingBalance) {
        return client.post().uri("/api/accounts").body(Map.of("ownerName", name, "openingBalance", openingBalance))
                .exchange((request, response) -> new ApiResponse(response.getStatusCode().value(),
                        JSON.readTree(response.bodyTo(String.class))));
    }

    private ApiResponse transfer(long sender, long receiver, String amount, UUID key) {
        return postTransfer(requestBody(sender, receiver, amount), key.toString());
    }

    private ApiResponse transfer(long sender, long receiver, String amount, UUID key, String deviceId) {
        var body = new HashMap<>(requestBody(sender, receiver, amount));
        body.put("deviceId", deviceId);
        return postTransfer(body, key.toString());
    }

    private Map<String, Object> requestBody(long sender, long receiver, String amount) {
        return Map.of("senderId", sender, "receiverId", receiver, "amount", new BigDecimal(amount));
    }

    private ApiResponse postTransfer(Map<String, Object> body, String key) {
        var request = client.post().uri("/api/transfers").body(body);
        if (key != null) {
            request.header("Idempotency-Key", key);
        }
        return request.exchange((ignored, response) -> new ApiResponse(response.getStatusCode().value(),
                JSON.readTree(response.bodyTo(String.class))));
    }

    private ApiResponse get(String path) {
        return client.get().uri(path).exchange((request, response) -> new ApiResponse(
                response.getStatusCode().value(), JSON.readTree(response.bodyTo(String.class))));
    }

    private JsonNode history(long accountId) {
        var result = get("/api/accounts/" + accountId + "/transactions");
        assertThat(result.status()).isEqualTo(200);
        return result.body();
    }

    private BigDecimal balance(long accountId) {
        var result = get("/api/accounts/" + accountId);
        assertThat(result.status()).isEqualTo(200);
        return result.body().get("balance").decimalValue();
    }

    private void assertBalance(long accountId, String expected) {
        assertThat(balance(accountId)).isEqualByComparingTo(expected);
    }

    private List<ApiResponse> concurrently(Supplier<ApiResponse> first, Supplier<ApiResponse> second)
            throws Exception {
        var barrier = new CyclicBarrier(2);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var firstResult = executor.submit(() -> {
                barrier.await(10, TimeUnit.SECONDS);
                return first.get();
            });
            var secondResult = executor.submit(() -> {
                barrier.await(10, TimeUnit.SECONDS);
                return second.get();
            });
            return List.of(firstResult.get(15, TimeUnit.SECONDS), secondResult.get(15, TimeUnit.SECONDS));
        }
    }

    private record ApiResponse(int status, JsonNode body) {
    }
}
