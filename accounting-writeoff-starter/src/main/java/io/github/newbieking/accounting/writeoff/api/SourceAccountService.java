package io.github.newbieking.accounting.writeoff.api;

import io.github.newbieking.accounting.core.model.Money;

import java.util.List;

/**
 * Multi-pocket source account command API (CASH_PRINCIPAL, BONUS, CREDIT, etc.).
 */
public interface SourceAccountService {

    void ensureAccounts(String tenantId, String partyId, String currency);

    AccountTxnView credit(AccountChangeCmd cmd);

    AccountTxnView debit(AccountChangeCmd cmd);

    List<AccountBalanceView> listBalances(String tenantId, String partyId, String currency);

    record AccountChangeCmd(
            String tenantId,
            String partyId,
            String accountType,
            Money amount,
            String refType,
            String refId,
            String memo,
            String idempotencyKey
    ) {}

    record AccountTxnView(
            long txnId,
            long accountId,
            String accountType,
            String direction,
            long amountMinor,
            long balanceAfterMinor
    ) {}

    record AccountBalanceView(
            long accountId,
            String accountType,
            String currency,
            long availableMinor,
            long frozenMinor,
            boolean withdrawable
    ) {}
}
