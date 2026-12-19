package com.fraudarena.simulation;

import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.SplittableRandom;
import java.util.stream.IntStream;

import static com.fraudarena.simulation.BotStrategy.*;
import static com.fraudarena.simulation.BotStrategy.Wallet.*;
import static com.fraudarena.simulation.SimulationSettings.*;
import static com.fraudarena.simulation.SimulationSettings.Profile.*;
import static java.util.Map.entry;

@Component
class BotStrategies {

    private final Map<Profile, BotStrategy> strategies = Map.ofEntries(
            entry(SPEEDSTER, this::speedster),
            entry(HIGH_VALUE, input -> shopping(input, 12_000, 25_000, false)),
            entry(ACCOUNT_TAKEOVER, this::accountTakeover),
            entry(CARD_TESTING, this::cardTesting),
            entry(MONEY_MULE, this::moneyMule),
            entry(CIRCULAR, this::circular),
            entry(STRUCTURING, this::structuring),
            entry(DORMANT, input -> shopping(input, 90, 600, false)),
            entry(COORDINATED, this::coordinated),
            entry(REGULAR_SHOPPER, input -> shopping(input, 5, 100, false)),
            entry(HIGH_INCOME, input -> shopping(input, 250, 4_800, true)),
            entry(FREQUENT_SHOPPER, this::frequentShopper),
            entry(BUSINESS, input -> shopping(input, 80, 9_000, true)),
            entry(SALARY_RECIPIENT, this::salaryRecipient),
            entry(OCCASIONAL_HIGH_VALUE, input -> shopping(input, 8_000, 18_000, true)),
            entry(NEW_CUSTOMER, input -> shopping(input, 8, 2_000, false)),
            entry(INFREQUENT_USER, input -> shopping(input, 12, 900, false)));

    List<Intent> plan(long randomKey, Bot bot, int tick, List<Long> wallets) {
        var random = new SplittableRandom(randomKey ^ (0x9E3779B97F4A7C15L * (tick + 1))
                ^ (0xD1B54A32D192ED03L * (bot.slot() + 1)));
        boolean establishBaseline = bot.profile() == ACCOUNT_TAKEOVER && tick == 0;
        if (!establishBaseline && random.nextInt(100) >= bot.frequency()) {
            return List.of();
        }
        return strategies.get(bot.profile()).plan(new Input(bot, tick, wallets, random));
    }

    private List<Intent> shopping(Input input, int min, int max, boolean mayTravel) {
        boolean travel = mayTravel && input.random().nextInt(10) < input.bot().difficulty().ordinal() + 1;
        int amount = input.random().nextInt(min, max + 1);
        return List.of(input.outgoing(input.merchant(), amount, travel ? input.device() + "-mobile" : input.device(),
                travel ? "REGION_B" : "REGION_A"));
    }

    private List<Intent> speedster(Input input) {
        int burst = 8 - input.bot().difficulty().ordinal();
        return IntStream.range(0, burst)
                .mapToObj(index -> input.outgoing(input.merchant(), input.random().nextInt(3, 40),
                        input.device(), "REGION_A")).toList();
    }

    private List<Intent> accountTakeover(Input input) {
        if (input.tick() == 0) {
            return List.of(input.intent(input.bot().accountId(), input.wallet(SHOP), 20, input.device(),
                    "REGION_A", false));
        }
        int amount = input.random().nextInt(120, 480);
        return List.of(input.outgoing(input.wallet(SERVICES), amount, input.device() + "-replacement", "REGION_C"));
    }

    private List<Intent> cardTesting(Input input) {
        return IntStream.range(0, 6)
                .mapToObj(index -> input.outgoing(input.wallet(MARKET), input.random().nextInt(3, 16),
                        input.device(), "REGION_B")).toList();
    }

    private List<Intent> moneyMule(Input input) {
        long collector = input.bot().accountId();
        return List.of(
                input.intent(input.wallet(SHOP), collector, 30, "virtual-funder-1", "REGION_A", true),
                input.intent(input.wallet(SERVICES), collector, 40, "virtual-funder-2", "REGION_A", true),
                input.intent(input.wallet(MARKET), collector, 45, "virtual-funder-3", "REGION_A", true),
                input.intent(input.wallet(PAYROLL), collector, 55, "virtual-funder-4", "REGION_A", true),
                input.intent(input.wallet(WALLET_B), collector, 60, "virtual-funder-5", "REGION_A", true),
                input.outgoing(input.wallet(NETWORK_RECEIVER), 135, input.device(), "REGION_A"));
    }

    private List<Intent> circular(Input input) {
        long first = input.bot().accountId();
        long second = input.wallet(WALLET_A);
        long third = input.wallet(WALLET_C);
        int amount = input.random().nextInt(12, 80);
        return List.of(input.outgoing(second, amount, input.device(), "REGION_A"),
                input.intent(second, third, amount, "virtual-circle-a", "REGION_A", true),
                input.intent(third, first, amount, "virtual-circle-c", "REGION_A", true));
    }

    private List<Intent> structuring(Input input) {
        int amount = input.random().nextInt(240, 700);
        return IntStream.range(0, 4)
                .mapToObj(index -> input.outgoing(input.wallet(WALLET_C), amount, input.device(), "REGION_A"))
                .toList();
    }

    private List<Intent> coordinated(Input input) {
        long receiver = input.wallet(NETWORK_RECEIVER);
        String sharedDevice = "virtual-shared-" + input.tick() / 5;
        return List.of(
                input.intent(input.wallet(WALLET_A), receiver, 24, sharedDevice, "REGION_B", true),
                input.intent(input.wallet(WALLET_B), receiver, 26, sharedDevice, "REGION_B", true),
                input.outgoing(receiver, 27, sharedDevice, "REGION_B"));
    }

    private List<Intent> frequentShopper(Input input) {
        return IntStream.range(0, input.random().nextInt(1, 4))
                .mapToObj(index -> input.outgoing(input.merchant(), input.random().nextInt(3, 22),
                        input.device(), "REGION_A")).toList();
    }

    private List<Intent> salaryRecipient(Input input) {
        if (input.tick() % 20 == 0) {
            return List.of(input.intent(input.wallet(PAYROLL), input.bot().accountId(), 1_750,
                    "virtual-payroll", "REGION_A", false));
        }
        return shopping(input, 10, 350, false);
    }
}
