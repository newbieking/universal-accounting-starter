package io.github.newbieking.accounting.writeoff.internal;

import io.github.newbieking.accounting.writeoff.spi.AccountTypePolicy;

import java.util.List;

public class DefaultAccountTypePolicy implements AccountTypePolicy {

    public static final String CASH_PRINCIPAL = "CASH_PRINCIPAL";
    public static final String BONUS = "BONUS";
    public static final String CREDIT = "CREDIT";

    @Override
    public boolean isWithdrawable(String accountType) {
        return CASH_PRINCIPAL.equalsIgnoreCase(accountType);
    }

    @Override
    public List<String> supportedAccountTypes() {
        return List.of(CASH_PRINCIPAL, BONUS, CREDIT);
    }
}
