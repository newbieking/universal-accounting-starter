package io.github.newbieking.accounting.writeoff.internal;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class DefaultRefundPriorityStrategyTest {

    private final DefaultRefundPriorityStrategy strategy = new DefaultRefundPriorityStrategy();
    private final DefaultAccountTypePolicy accountPolicy = new DefaultAccountTypePolicy();

    @Test
    void enforcesAntiCashoutRefundOrder() {
        int pPayment = strategy.priorityOf("PAYMENT", "WECHAT");
        int pPrincipal = strategy.priorityOf("ACCOUNT", "ACCOUNT:CASH_PRINCIPAL");
        int pCredit = strategy.priorityOf("ACCOUNT", "ACCOUNT:CREDIT");
        int pBonus = strategy.priorityOf("ACCOUNT", "ACCOUNT:BONUS");

        assertTrue(pPayment < pPrincipal);
        assertTrue(pPrincipal < pCredit);
        assertTrue(pCredit < pBonus);
    }

    @Test
    void bonusIsNeverWithdrawable() {
        assertTrue(accountPolicy.isWithdrawable("CASH_PRINCIPAL"));
        assertFalse(accountPolicy.isWithdrawable("BONUS"));
        assertFalse(accountPolicy.isWithdrawable("CREDIT"));
    }
}
