package io.github.newbieking.accounting.payment.internal;

import io.github.newbieking.accounting.core.exception.AccountingErrorCode;
import io.github.newbieking.accounting.core.exception.AccountingException;
import io.github.newbieking.accounting.core.model.BizContext;
import io.github.newbieking.accounting.core.model.Money;
import io.github.newbieking.accounting.core.spi.AccountingEventPublisher;
import io.github.newbieking.accounting.core.spi.AccountingEventPublisher.AccountingEvent;
import io.github.newbieking.accounting.core.spi.DocumentNoGenerator;
import io.github.newbieking.accounting.core.spi.IdempotencyExecutor;
import io.github.newbieking.accounting.payment.api.PaymentReceiptService;
import io.github.newbieking.accounting.payment.spi.PaymentChannelAdapter;
import io.github.newbieking.accounting.payment.spi.PaymentChannelAdapter.ChannelPayCommand;
import io.github.newbieking.accounting.payment.spi.PaymentChannelAdapter.ChannelRefundCommand;
import io.github.newbieking.accounting.payment.spi.PaymentChannelAdapter.ChannelTxnResult;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

public class JdbcPaymentReceiptService implements PaymentReceiptService {

    private final JdbcTemplate jdbc;
    private final IdempotencyExecutor idempotency;
    private final DocumentNoGenerator noGenerator;
    private final AccountingEventPublisher eventPublisher;
    private final Map<String, PaymentChannelAdapter> adapters;

    public JdbcPaymentReceiptService(
            JdbcTemplate jdbc,
            IdempotencyExecutor idempotency,
            DocumentNoGenerator noGenerator,
            AccountingEventPublisher eventPublisher,
            List<PaymentChannelAdapter> adapterList
    ) {
        this.jdbc = jdbc;
        this.idempotency = idempotency;
        this.noGenerator = noGenerator;
        this.eventPublisher = eventPublisher;
        this.adapters = adapterList.stream()
                .collect(Collectors.toMap(a -> a.channelCode().trim().toUpperCase(), a -> a));
    }

    @Override
    @Transactional
    public PaymentReceiptView recordPay(RecordPayCmd cmd) {
        cmd.amount().requirePositive("amount");
        String channel = normalizeChannel(cmd.channel());
        String tenantId = cmd.ctx().tenantId();

        return idempotency.execute(
                tenantId, "PAYMENT_PAY", cmd.idempotencyKey(), cmd, PaymentReceiptView.class,
                () -> {
                    String receiptNo = noGenerator.nextNo(tenantId, "RCPT");
                    String resolvedChannelTxnId = cmd.channelTxnId();
                    String status = "SUCCESS";

                    PaymentChannelAdapter adapter = adapters.get(channel);
                    if (adapter != null && (resolvedChannelTxnId == null || resolvedChannelTxnId.isBlank())) {
                        ChannelTxnResult res = adapter.pay(new ChannelPayCommand(
                                cmd.ctx(), receiptNo, cmd.amount(), cmd.memo(),
                                cmd.channelParams() == null ? Map.of() : cmd.channelParams()
                        ));
                        resolvedChannelTxnId = res.channelTxnId();
                        status = res.success() ? "SUCCESS" : "FAILED";
                    }

                    long settledMinor = ("SUCCESS".equals(status) && cmd.autoSettle()) ? cmd.amount().minor() : 0L;
                    long id = jdbc.queryForObject(
                            """
                            INSERT INTO acc_payment_receipt (
                                tenant_id, receipt_no, party_id, biz_type, biz_order_no,
                                channel, channel_txn_id, txn_type, origin_receipt_id,
                                currency, amount_minor, settled_minor, refunded_minor, status, memo
                            ) VALUES (?, ?, ?, ?, ?, ?, ?, 'PAY', NULL, ?, ?, ?, 0, ?, ?)
                            RETURNING id
                            """,
                            Long.class,
                            tenantId, receiptNo, cmd.ctx().partyId(), cmd.ctx().bizType(), cmd.ctx().bizOrderNo(),
                            channel, resolvedChannelTxnId, cmd.amount().currency(), cmd.amount().minor(),
                            settledMinor, status, cmd.memo()
                    );

                    if ("SUCCESS".equals(status)) {
                        eventPublisher.publish(new AccountingEvent(
                                null, tenantId, "PAYMENT_SETTLED", "PAYMENT_RECEIPT", String.valueOf(id),
                                cmd.amount().currency(),
                                Map.of("receiptNo", receiptNo, "channel", channel, "amountMinor", cmd.amount().minor(),
                                        "partyId", cmd.ctx().partyId(), "bizType", cmd.ctx().bizType())
                        ));
                    }

                    return new PaymentReceiptView(
                            id, receiptNo, channel, "PAY",
                            cmd.amount().minor(), settledMinor, 0L, cmd.amount().currency(), status
                    );
                }
        ).data();
    }

    @Override
    @Transactional
    public PaymentReceiptView refund(RefundPaymentCmd cmd) {
        cmd.refundAmount().requirePositive("refundAmount");

        return idempotency.execute(
                cmd.tenantId(), "PAYMENT_REFUND", cmd.idempotencyKey(), cmd, PaymentReceiptView.class,
                () -> {
                    List<Map<String, Object>> rows = jdbc.queryForList(
                            "SELECT * FROM acc_payment_receipt WHERE tenant_id = ? AND id = ? FOR UPDATE",
                            cmd.tenantId(), cmd.originReceiptId()
                    );
                    if (rows.isEmpty()) {
                        throw new AccountingException(AccountingErrorCode.NOT_FOUND, "Origin payment receipt not found: " + cmd.originReceiptId());
                    }
                    Map<String, Object> orig = rows.get(0);
                    if (!"PAY".equals(orig.get("txn_type")) || !"SUCCESS".equals(orig.get("status"))) {
                        throw new AccountingException(AccountingErrorCode.INVALID_STATE, "Only SUCCESS PAY receipt can be refunded");
                    }
                    String origCurrency = ((String) orig.get("currency")).trim();
                    if (!origCurrency.equals(cmd.refundAmount().currency())) {
                        throw new AccountingException(AccountingErrorCode.CURRENCY_MISMATCH, "Refund currency mismatch: " + origCurrency);
                    }
                    long origAmount = ((Number) orig.get("amount_minor")).longValue();
                    long origRefunded = ((Number) orig.get("refunded_minor")).longValue();
                    if (cmd.refundAmount().minor() > origAmount - origRefunded) {
                        throw new AccountingException(AccountingErrorCode.REFUND_EXCEEDS_LIMIT, "Refund amount exceeds remaining refundable receipt balance");
                    }

                    String channel = (String) orig.get("channel");
                    String partyId = (String) orig.get("party_id");
                    String bizType = (String) orig.get("biz_type");
                    String bizOrderNo = (String) orig.get("biz_order_no");
                    String refundNo = noGenerator.nextNo(cmd.tenantId(), "REFUND");
                    String refundChannelTxnId = null;

                    PaymentChannelAdapter adapter = adapters.get(channel);
                    if (adapter != null) {
                        ChannelTxnResult res = adapter.refund(new ChannelRefundCommand(
                                new BizContext(cmd.tenantId(), partyId, bizType, bizOrderNo),
                                refundNo, (String) orig.get("channel_txn_id"), cmd.refundAmount(), cmd.reason()
                        ));
                        if (!res.success()) {
                            throw new AccountingException(AccountingErrorCode.CHANNEL_EXECUTION_FAILED,
                                    "Channel refund failed: " + res.failureReason());
                        }
                        refundChannelTxnId = res.channelTxnId();
                    }

                    long refundId = jdbc.queryForObject(
                            """
                            INSERT INTO acc_payment_receipt (
                                tenant_id, receipt_no, party_id, biz_type, biz_order_no,
                                channel, channel_txn_id, txn_type, origin_receipt_id,
                                currency, amount_minor, settled_minor, refunded_minor, status, memo
                            ) VALUES (?, ?, ?, ?, ?, ?, ?, 'REFUND', ?, ?, ?, ?, 0, 'SUCCESS', ?)
                            RETURNING id
                            """,
                            Long.class,
                            cmd.tenantId(), refundNo, partyId, bizType, bizOrderNo,
                            channel, refundChannelTxnId, cmd.originReceiptId(),
                            origCurrency, cmd.refundAmount().minor(), cmd.refundAmount().minor(), cmd.reason()
                    );

                    jdbc.update(
                            "UPDATE acc_payment_receipt SET refunded_minor = refunded_minor + ?, updated_at = now() WHERE id = ?",
                            cmd.refundAmount().minor(), cmd.originReceiptId()
                    );

                    eventPublisher.publish(new AccountingEvent(
                            null, cmd.tenantId(), "PAYMENT_REFUNDED", "PAYMENT_RECEIPT", String.valueOf(refundId),
                            origCurrency,
                            Map.of("receiptNo", refundNo, "originReceiptId", cmd.originReceiptId(),
                                    "channel", channel, "amountMinor", cmd.refundAmount().minor())
                    ));

                    return new PaymentReceiptView(
                            refundId, refundNo, channel, "REFUND",
                            cmd.refundAmount().minor(), cmd.refundAmount().minor(), 0L, origCurrency, "SUCCESS"
                    );
                }
        ).data();
    }

    private String normalizeChannel(String channel) {
        if (channel == null || channel.isBlank()) {
            throw new AccountingException(AccountingErrorCode.INVALID_ARGUMENT, "channel must not be blank");
        }
        return channel.trim().toUpperCase();
    }
}
