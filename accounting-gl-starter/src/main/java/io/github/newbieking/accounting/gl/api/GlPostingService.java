package io.github.newbieking.accounting.gl.api;

import io.github.newbieking.accounting.gl.spi.AccountingRuleEngine.GlEntrySpec;

import java.time.LocalDate;
import java.util.List;

/**
 * Double-entry General Ledger posting, reversal (FB08), and Outbox consumer API.
 */
public interface GlPostingService {

    void ensureAccount(String tenantId, String accountCode, String accountName, String category, String normalSide, boolean isControl);

    void ensureDefaultChartOfAccounts(String tenantId);

    VoucherView postVoucher(PostVoucherCmd cmd);

    VoucherView reverseVoucher(ReverseVoucherCmd cmd);

    int consumePendingOutboxEvents(String tenantId, int batchSize);

    record PostVoucherCmd(
            String tenantId,
            LocalDate bizDate,
            String currency,
            String sourceType,      // AUTO / MANUAL / REVERSAL
            String sourceEventId,   // optional: idempotency key from acc_outbox_event
            Long reversedVoucherId,
            List<GlEntrySpec> entries,
            String memo,
            String idempotencyKey
    ) {}

    record ReverseVoucherCmd(
            String tenantId,
            long voucherId,
            LocalDate reversalDate,
            String reason,
            String idempotencyKey
    ) {}

    record VoucherView(
            long voucherId,
            String voucherNo,
            String periodYm,
            String currency,
            long totalDebitMinor,
            long totalCreditMinor
    ) {}
}
