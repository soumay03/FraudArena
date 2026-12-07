package com.fraudarena.simulation;

import com.fraudarena.transaction.TransferRequest;

import java.math.BigDecimal;
import java.util.List;
import java.util.SplittableRandom;

import static com.fraudarena.simulation.SimulationSettings.Bot;

interface BotStrategy {

    List<Intent> plan(Input input);

    enum Wallet { SHOP, SERVICES, MARKET, PAYROLL, WALLET_A, WALLET_B, WALLET_C, NETWORK_RECEIVER }

    record Intent(TransferRequest request, boolean syntheticFraud) {
    }

    record Input(Bot bot, int tick, List<Long> wallets, SplittableRandom random) {

        long wallet(Wallet wallet) {
            return wallets.get(wallet.ordinal());
        }

        long merchant() {
            return wallets.get(random.nextInt(3));
        }

        String device() {
            return "virtual-device-" + bot.slot();
        }

        Intent intent(long sender, long receiver, int units, String device, String location, boolean syntheticFraud) {
            long cents = (long) units * (100 + 20L * (bot.intensity() - 1));
            int variation = switch (bot.difficulty()) {
                case EASY -> syntheticFraud ? 110 : 90;
                case NORMAL -> 100;
                case HARD -> syntheticFraud ? 90 : 110;
            };
            cents = cents * variation / 100;
            return new Intent(new TransferRequest(sender, receiver, BigDecimal.valueOf(cents, 2), device, location),
                    syntheticFraud);
        }

        Intent outgoing(long receiver, int units, String device, String location) {
            return intent(bot.accountId(), receiver, units, device, location, bot.profile().syntheticFraud);
        }
    }
}
