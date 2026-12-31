package io.github.newbieking.accounting.writeoff.api;

import io.github.newbieking.accounting.core.model.BizContext;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * Core command API for blue/red bills, multi-source writeoff clearing, and line-level red refunds.
 */
public interface BillingWriteoffService {

    BillView issueBlueBill(IssueBlueBillCmd cmd);

    BillView applyWriteoff(ApplyWriteoffCmd cmd);

    RedRefundView redRefundLine(RedRefundLineCmd cmd);

    void resetClearing(ResetClearingCmd cmd);

    void resetClearingByRecord(ResetClearingByRecordCmd cmd);

    List<WriteoffRecordView> listWriteoffRecords(String tenantId, long billId);

    record BillLineInput(
            String itemType,
            String itemCode,
            String itemName,
            int quantity,
            long unitPriceMinor,
            long amountMinor,
            Long explicitDiscountMinor,
            Map<String, Object> bizMeta,
            long taxMinor
    ) {
        public BillLineInput(
                String itemType,
                String itemCode,
                String itemName,
                int quantity,
                long unitPriceMinor,
                long amountMinor,
                Long explicitDiscountMinor,
                Map<String, Object> bizMeta
        ) {
            this(itemType, itemCode, itemName, quantity, unitPriceMinor, amountMinor, explicitDiscountMinor, bizMeta, 0L);
        }
    }

    record IssueBlueBillCmd(
            BizContext ctx,
            String currency,
            List<BillLineInput> lines,
            long totalDiscountMinor,
            String discountLabel,
            LocalDate periodStart,
            LocalDate periodEnd,
            String uniqueBizKey,
            String memo,
            String idempotencyKey
    ) {}

    record WriteoffSourceInput(
            String sourceType,        // PAYMENT / ACCOUNT / COUPON
            String sourceKey,         // channel code (WECHAT) or accountType (CASH_PRINCIPAL) or coupon code
            Long existingReceiptId,   // optional: bind to an existing payment_receipt
            long amountMinor
    ) {}

    record ApplyWriteoffCmd(
            String tenantId,
            long billId,
            List<WriteoffSourceInput> sources,
            String idempotencyKey
    ) {}

    record RedRefundLineCmd(
            String tenantId,
            long billId,
            long billLineId,
            Long refundMinor,
            String reason,
            String idempotencyKey
    ) {}

    record ResetClearingCmd(
            String tenantId,
            long billId,
            String reason,
            String idempotencyKey
    ) {}

    record ResetClearingByRecordCmd(
            String tenantId,
            long writeoffRecordId,
            String reason,
            String idempotencyKey
    ) {}

    record WriteoffRecordView(
            long id,
            String writeoffNo,
            String sourceMode,
            Long reversalOfId,
            long billId,
            long amountMinor,
            String currency,
            String status,
            String memo
    ) {}

    record BillView(
            long billId,
            String billNo,
            String entryType,
            String currency,
            long totalMinor,
            long settledMinor,
            long refundedMinor,
            String status
    ) {}

    record RedRefundView(
            long redBillId,
            String redBillNo,
            long refundedMinor,
            String origBillStatus
    ) {}
}
