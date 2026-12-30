package io.github.newbieking.accounting.payment.api;

import io.github.newbieking.accounting.core.model.BizContext;
import io.github.newbieking.accounting.core.model.Money;

import java.util.Map;

/**
 * Semantic command API for external payment receipts and original-route refunds.
 */
public interface PaymentReceiptService {

    PaymentReceiptView recordPay(RecordPayCmd cmd);

    PaymentReceiptView refund(RefundPaymentCmd cmd);

    record RecordPayCmd(
            BizContext ctx,
            String channel,
            Money amount,
            String channelTxnId,
            boolean autoSettle,
            String memo,
            String idempotencyKey,
            Map<String, Object> channelParams
    ) {}

    record RefundPaymentCmd(
            String tenantId,
            long originReceiptId,
            Money refundAmount,
            String reason,
            String idempotencyKey
    ) {}

    record PaymentReceiptView(
            long id,
            String receiptNo,
            String channel,
            String txnType,
            long amountMinor,
            long settledMinor,
            long refundedMinor,
            String currency,
            String status
    ) {}
}
