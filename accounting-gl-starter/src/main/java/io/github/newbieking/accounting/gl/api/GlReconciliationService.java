package io.github.newbieking.accounting.gl.api;

import java.util.List;

/**
 * General Ledger reconciliation API: Trial Balance and GL-to-Subledger tie-out verification.
 */
public interface GlReconciliationService {

    List<TrialBalanceRow> queryTrialBalance(String tenantId, String currency);

    SubledgerTieOutReport checkSubledgerTieOut(String tenantId, String arAccountCode, String currency);

    record TrialBalanceRow(
            String accountCode,
            String accountName,
            String category,
            String normalSide,
            String currency,
            long debitTotalMinor,
            long creditTotalMinor,
            long balanceMinor
    ) {}

    record SubledgerTieOutReport(
            String tenantId,
            String arAccountCode,
            String currency,
            long glArMinor,
            long subledgerOpenMinor,
            long differenceMinor,
            boolean balanced
    ) {}
}
