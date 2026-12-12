package com.fraudarena.fraud;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.math.BigDecimal;

import static com.fraudarena.fraud.AccountContext.DeviceFamiliarity.KNOWN;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class BehaviorRuleTests {
    @ParameterizedTest
    @EnumSource(BehaviorRule.class)
    void eachRuleDistinguishesItsTriggerFromRoutineAccountActivity(BehaviorRule rule) {
        var signals = mock(AccountContext.Signals.class);
        var amount = new BigDecimal("15000");
        switch (rule) {
            case LOCATION -> when(signals.unfamiliarLocation()).thenReturn(true);
            case FAILED_ATTEMPTS -> when(signals.recentFailures()).thenReturn(3L);
            case DUPLICATE -> when(signals.duplicates()).thenReturn(3L);
            case RELATIONSHIP -> {
                when(signals.receiverSenders()).thenReturn(4L);
                when(signals.newCounterparty()).thenReturn(true);
            }
            case CIRCULAR -> when(signals.closesCycle()).thenReturn(true);
            case COORDINATION -> when(signals.coordinatedSenders()).thenReturn(2L);
            case NEW_ACCOUNT -> when(signals.accountAgeDays()).thenReturn(6L);
            case DORMANCY -> when(signals.inactiveDays()).thenReturn(30L);
            case SPENDING -> {
                when(signals.completedSamples()).thenReturn(3);
                when(signals.typicalAmount()).thenReturn(new BigDecimal("3750"));
            }
            case BEHAVIOR -> {
                when(signals.completedSamples()).thenReturn(4);
                when(signals.typicalAmount()).thenReturn(new BigDecimal("7500"));
                when(signals.newCounterparty()).thenReturn(true);
            }
            case TIMING -> when(signals.unfamiliarHour()).thenReturn(true);
        }
        var hit = rule.evaluate(amount, new AccountContext(0, KNOWN, signals));
        assertThat(hit.ruleId()).isEqualTo(rule.name());
        assertThat(hit.points()).isEqualTo(rule.points()).isPositive();
        assertThat(hit.explanation()).isNotBlank();
        assertThat(rule.evaluate(amount, new AccountContext(0, KNOWN)).points()).isZero();
    }
}
