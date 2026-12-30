package io.github.newbieking.accounting.writeoff.internal;

import io.github.newbieking.accounting.writeoff.spi.RefundPriorityStrategy;

/**
 * Default anti-cashout priority: PAYMENT (1) -> CASH_PRINCIPAL (2) -> CREDIT (3) -> BONUS (4).
 */
public class DefaultRefundPriorityStrategy implements RefundPriorityStrategy {

    @Override
    public int priorityOf(String sourceType, String sourceLabel) {
        if ("PAYMENT".equalsIgnoreCase(sourceType)) {
            return 1;
        }
        if ("ACCOUNT:CASH_PRINCIPAL".equalsIgnoreCase(sourceLabel)) {
            return 2;
        }
        if ("ACCOUNT:CREDIT".equalsIgnoreCase(sourceLabel)) {
            return 3;
        }
        return 4;
    }
}
