package com.fraudarena.simulation;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.List;

import static com.fraudarena.simulation.SimulationSettings.*;
import static org.assertj.core.api.Assertions.assertThat;

class BotStrategiesTests {
    private final BotStrategies strategies = new BotStrategies();
    private final List<Long> wallets = List.of(1L, 2L, 3L, 4L, 5L, 6L, 7L, 8L);

    @ParameterizedTest
    @EnumSource(Profile.class)
    void profilesProduceRepeatableBoundedTransfersAndCorrectEvaluationLabels(Profile profile) {
        var bot = new Bot(0, profile, 100L, 100, 1, Difficulty.NORMAL, true);
        var intents = strategies.plan(17, bot, 1, wallets);
        assertThat(intents).isEqualTo(strategies.plan(17, bot, 1, wallets));
        assertThat(intents.size()).isBetween(1, MAX_EVENTS_PER_BOT);
        assertThat(intents).allSatisfy(intent -> {
            assertThat(intent.syntheticFraud()).isEqualTo(profile.syntheticFraud);
            assertThat(intent.request().amount()).isPositive();
            assertThat(intent.request().receiverId()).isNotEqualTo(intent.request().senderId());
            assertThat(intent.request().deviceId()).isNotBlank();
        });
        switch (profile) {
            case SPEEDSTER -> assertThat(intents).hasSize(7);
            case CARD_TESTING, MONEY_MULE -> assertThat(intents).hasSize(6);
            case COORDINATED, CIRCULAR -> assertThat(intents).hasSize(3);
            case STRUCTURING -> {
                assertThat(intents).hasSize(4);
                assertThat(intents).extracting(i -> i.request().amount()).containsOnly(intents.getFirst().request().amount());
            }
            case REGULAR_SHOPPER -> assertThat(intents.getFirst().request().amount()).isBetween(
                    java.math.BigDecimal.valueOf(5), java.math.BigDecimal.valueOf(100));
            default -> { }
        }
    }

    @Test
    void takeoverWarmupIsLegitimateAndPaydayIsAnIncomingPayment() {
        var takeover = new Bot(0, Profile.ACCOUNT_TAKEOVER, 100L, 1, 1, Difficulty.NORMAL, true);
        assertThat(strategies.plan(1, takeover, 0, wallets)).singleElement()
                .satisfies(intent -> assertThat(intent.syntheticFraud()).isFalse());
        var salary = new Bot(2, Profile.SALARY_RECIPIENT, 101L, 100, 1, Difficulty.NORMAL, true);
        var payday = strategies.plan(1, salary, 20, wallets).getFirst();
        assertThat(payday.request().receiverId()).isEqualTo(101L);
        assertThat(payday.request().senderId()).isEqualTo(wallets.get(BotStrategy.Wallet.PAYROLL.ordinal()));
        assertThat(payday.syntheticFraud()).isFalse();
    }
}
