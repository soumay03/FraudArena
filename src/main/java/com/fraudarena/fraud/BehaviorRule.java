package com.fraudarena.fraud;

import java.math.BigDecimal;
import java.util.function.BiPredicate;

enum BehaviorRule implements FraudRule {
    LOCATION(25, "Location differs from the sender's previously observed locations.",
            (amount, signal) -> signal.unfamiliarLocation()),
    FAILED_ATTEMPTS(30, "At least three attempts failed for this sender within the last 15 minutes.",
            (amount, signal) -> signal.recentFailures() >= 3),
    DUPLICATE(20, "At least three matching attempts were recorded in the last two minutes.",
            (amount, signal) -> atLeast(amount, 20) && signal.duplicates() >= 3),
    RELATIONSHIP(25, "This new recipient has received funds from at least four senders in the last day.",
            (amount, signal) -> signal.newCounterparty() && signal.receiverSenders() >= 4),
    CIRCULAR(45, "This transfer would close a recent three-account payment cycle.",
            (amount, signal) -> signal.closesCycle()),
    COORDINATION(45, "At least two other senders used this device with this recipient in the last five minutes.",
            (amount, signal) -> signal.coordinatedSenders() >= 2),
    NEW_ACCOUNT(25, "A sender less than seven days old with no completed transfers is attempting a large transfer.",
            (amount, signal) -> atLeast(amount, 15_000) && signal.accountAgeDays() < 7
                    && signal.completedSamples() == 0),
    DORMANCY(45, "The sender has had no recorded activity for at least 30 days.",
            (amount, signal) -> signal.inactiveDays() >= 30),
    SPENDING(25, "The amount is at least four times the sender's median completed outgoing transfer.",
            (amount, signal) -> atLeast(amount, 100) && signal.completedSamples() >= 3
                    && amount.compareTo(signal.typicalAmount().multiply(BigDecimal.valueOf(4))) >= 0),
    BEHAVIOR(20, "The sender is paying a new recipient an amount at least double their usual transfer size.",
            (amount, signal) -> atLeast(amount, 100) && signal.completedSamples() >= 4 && signal.newCounterparty()
                    && amount.compareTo(signal.typicalAmount().multiply(BigDecimal.valueOf(2))) >= 0),
    TIMING(15, "The transaction falls outside the sender's observed UTC hours.",
            (amount, signal) -> signal.unfamiliarHour());

    private final int points;
    private final String explanation;
    private final BiPredicate<BigDecimal, AccountContext.Signals> matches;

    BehaviorRule(int points, String explanation, BiPredicate<BigDecimal, AccountContext.Signals> matches) {
        this.points = points;
        this.explanation = explanation;
        this.matches = matches;
    }

    int points() {
        return points;
    }

    @Override
    public RuleResult evaluate(BigDecimal amount, AccountContext context) {
        return new RuleResult(name(), matches.test(amount, context.signals()) ? points : 0, explanation);
    }

    private static boolean atLeast(BigDecimal amount, int threshold) {
        return amount.compareTo(BigDecimal.valueOf(threshold)) >= 0;
    }
}
