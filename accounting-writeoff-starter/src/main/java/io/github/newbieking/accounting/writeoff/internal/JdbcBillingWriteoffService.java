package io.github.newbieking.accounting.writeoff.internal;

import io.github.newbieking.accounting.core.autoconfigure.AccountingProperties.ClearedBillRedPolicy;
import io.github.newbieking.accounting.core.exception.AccountingErrorCode;
import io.github.newbieking.accounting.core.exception.AccountingException;
import io.github.newbieking.accounting.core.model.BizContext;
import io.github.newbieking.accounting.core.model.Money;
import io.github.newbieking.accounting.core.spi.AccountingEventPublisher;
import io.github.newbieking.accounting.core.spi.AccountingEventPublisher.AccountingEvent;
import io.github.newbieking.accounting.core.spi.AuditRecorder;
import io.github.newbieking.accounting.core.spi.AuditRecorder.AuditEntry;
import io.github.newbieking.accounting.core.spi.DocumentNoGenerator;
import io.github.newbieking.accounting.core.spi.IdempotencyExecutor;
import io.github.newbieking.accounting.payment.api.PaymentReceiptService;
import io.github.newbieking.accounting.payment.api.PaymentReceiptService.PaymentReceiptView;
import io.github.newbieking.accounting.payment.api.PaymentReceiptService.RecordPayCmd;
import io.github.newbieking.accounting.payment.api.PaymentReceiptService.RefundPaymentCmd;
import io.github.newbieking.accounting.writeoff.api.BillingWriteoffService;
import io.github.newbieking.accounting.writeoff.api.SourceAccountService;
import io.github.newbieking.accounting.writeoff.api.SourceAccountService.AccountChangeCmd;
import io.github.newbieking.accounting.writeoff.api.SourceAccountService.AccountTxnView;
import io.github.newbieking.accounting.writeoff.spi.DiscountAllocator;
import io.github.newbieking.accounting.writeoff.spi.RefundPriorityStrategy;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.util.Comparator;
import java.util.List;
import java.util.Map;

public class JdbcBillingWriteoffService implements BillingWriteoffService {

    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;
    private final IdempotencyExecutor idempotency;
    private final DocumentNoGenerator noGenerator;
    private final AccountingEventPublisher eventPublisher;
    private final PaymentReceiptService paymentService;
    private final SourceAccountService accountService;
    private final DiscountAllocator discountAllocator;
    private final RefundPriorityStrategy refundPriorityStrategy;
    private final ClearedBillRedPolicy clearedBillRedPolicy;
    private final AuditRecorder auditRecorder;

    public JdbcBillingWriteoffService(
            JdbcTemplate jdbc,
            ObjectMapper mapper,
            IdempotencyExecutor idempotency,
            DocumentNoGenerator noGenerator,
            AccountingEventPublisher eventPublisher,
            PaymentReceiptService paymentService,
            SourceAccountService accountService,
            DiscountAllocator discountAllocator,
            RefundPriorityStrategy refundPriorityStrategy
    ) {
        this(jdbc, mapper, idempotency, noGenerator, eventPublisher, paymentService, accountService,
                discountAllocator, refundPriorityStrategy, ClearedBillRedPolicy.AUTO_REVERSE_ALLOCATION, null);
    }

    public JdbcBillingWriteoffService(
            JdbcTemplate jdbc,
            ObjectMapper mapper,
            IdempotencyExecutor idempotency,
            DocumentNoGenerator noGenerator,
            AccountingEventPublisher eventPublisher,
            PaymentReceiptService paymentService,
            SourceAccountService accountService,
            DiscountAllocator discountAllocator,
            RefundPriorityStrategy refundPriorityStrategy,
            ClearedBillRedPolicy clearedBillRedPolicy,
            AuditRecorder auditRecorder
    ) {
        this.jdbc = jdbc;
        this.mapper = mapper;
        this.idempotency = idempotency;
        this.noGenerator = noGenerator;
        this.eventPublisher = eventPublisher;
        this.paymentService = paymentService;
        this.accountService = accountService;
        this.discountAllocator = discountAllocator;
        this.refundPriorityStrategy = refundPriorityStrategy;
        this.clearedBillRedPolicy = clearedBillRedPolicy == null
                ? ClearedBillRedPolicy.AUTO_REVERSE_ALLOCATION
                : clearedBillRedPolicy;
        this.auditRecorder = auditRecorder;
    }

    @Override
    @Transactional
    public BillView issueBlueBill(IssueBlueBillCmd cmd) {
        if (cmd.lines() == null || cmd.lines().isEmpty()) {
            throw new AccountingException(AccountingErrorCode.INVALID_ARGUMENT, "Bill must have at least one line");
        }
        String currency = new Money(0, cmd.currency()).currency();
        String tenantId = cmd.ctx().tenantId();

        return idempotency.execute(
                tenantId, "BILL_ISSUE_BLUE", cmd.idempotencyKey(), cmd, BillView.class,
                () -> {
                    long[] lineAmounts = new long[cmd.lines().size()];
                    long subtotal = 0;
                    boolean allExplicit = true;
                    for (int i = 0; i < cmd.lines().size(); i++) {
                        BillLineInput line = cmd.lines().get(i);
                        lineAmounts[i] = line.amountMinor();
                        subtotal = Math.addExact(subtotal, line.amountMinor());
                        if (line.explicitDiscountMinor() == null) {
                            allExplicit = false;
                        }
                    }

                    long[] lineDiscounts;
                    if (allExplicit) {
                        lineDiscounts = new long[cmd.lines().size()];
                        long sumDisc = 0;
                        for (int i = 0; i < cmd.lines().size(); i++) {
                            lineDiscounts[i] = cmd.lines().get(i).explicitDiscountMinor();
                            sumDisc = Math.addExact(sumDisc, lineDiscounts[i]);
                        }
                        if (sumDisc != cmd.totalDiscountMinor()) {
                            throw new AccountingException(AccountingErrorCode.INVALID_ARGUMENT,
                                    "Sum of explicit line discounts (" + sumDisc + ") != totalDiscountMinor (" + cmd.totalDiscountMinor() + ")");
                        }
                    } else {
                        lineDiscounts = discountAllocator.allocate(lineAmounts, cmd.totalDiscountMinor());
                    }

                    long total = Math.subtractExact(subtotal, cmd.totalDiscountMinor());
                    if (total < 0) {
                        throw new AccountingException(AccountingErrorCode.INVALID_ARGUMENT, "Bill totalMinor cannot be negative");
                    }
                    long totalTax = 0L;
                    for (BillLineInput line : cmd.lines()) {
                        if (line.taxMinor() < 0) {
                            throw new AccountingException(AccountingErrorCode.INVALID_ARGUMENT, "Line taxMinor cannot be negative");
                        }
                        totalTax = Math.addExact(totalTax, line.taxMinor());
                    }
                    if (totalTax > total) {
                        throw new AccountingException(AccountingErrorCode.INVALID_ARGUMENT,
                                "Bill taxMinor (" + totalTax + ") exceeds totalMinor (" + total + ")");
                    }

                    String billNo = noGenerator.nextNo(tenantId, "BILL");
                    long billId = jdbc.queryForObject(
                            """
                            INSERT INTO acc_bill (
                                tenant_id, bill_no, party_id, biz_type, biz_order_no, unique_biz_key,
                                entry_type, original_bill_id, currency,
                                subtotal_minor, discount_minor, total_minor, tax_minor, settled_minor, refunded_minor,
                                status, discount_label, period_start, period_end, memo
                            ) VALUES (?, ?, ?, ?, ?, ?, 'BLUE', NULL, ?, ?, ?, ?, ?, 0, 0, 'OPEN', ?, ?, ?, ?)
                            RETURNING id
                            """,
                            Long.class,
                            tenantId, billNo, cmd.ctx().partyId(), cmd.ctx().bizType(), cmd.ctx().bizOrderNo(), cmd.uniqueBizKey(),
                            currency, subtotal, cmd.totalDiscountMinor(), total, totalTax,
                            cmd.discountLabel(), cmd.periodStart(), cmd.periodEnd(), cmd.memo()
                    );

                    for (int i = 0; i < cmd.lines().size(); i++) {
                        BillLineInput line = cmd.lines().get(i);
                        long disc = lineDiscounts[i];
                        long net = Math.subtractExact(line.amountMinor(), disc);
                        jdbc.update(
                                """
                                INSERT INTO acc_bill_line (
                                    bill_id, line_no, original_line_id, item_type, item_code, item_name,
                                    quantity, unit_price_minor, amount_minor, discount_minor, net_minor, tax_minor, biz_meta
                                ) VALUES (?, ?, NULL, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?::jsonb)
                                """,
                                billId, i + 1, line.itemType(), line.itemCode(), line.itemName(),
                                line.quantity(), line.unitPriceMinor(), line.amountMinor(), disc, net, line.taxMinor(), toJson(line.bizMeta())
                        );
                    }

                    if (cmd.totalDiscountMinor() > 0) {
                        String code = (cmd.discountLabel() == null || cmd.discountLabel().isBlank())
                                ? "DISCOUNT" : cmd.discountLabel().trim();
                        jdbc.update(
                                """
                                INSERT INTO acc_bill_discount (
                                    tenant_id, bill_id, bill_line_id, discount_type, discount_code,
                                    bearer, currency, amount_minor, biz_meta
                                ) VALUES (?, ?, NULL, 'COUPON', ?, 'MERCHANT', ?, ?, '{}'::jsonb)
                                """,
                                tenantId, billId, code, currency, cmd.totalDiscountMinor()
                        );
                    }

                    eventPublisher.publish(new AccountingEvent(
                            null, tenantId, "BILL_ISSUED", "BILL", String.valueOf(billId), currency,
                            Map.of("billId", billId, "billNo", billNo, "partyId", cmd.ctx().partyId(),
                                    "entryType", "BLUE", "bizType", cmd.ctx().bizType(),
                                    "totalMinor", total, "taxMinor", totalTax, "discountMinor", cmd.totalDiscountMinor())
                    ));

                    return new BillView(billId, billNo, "BLUE", currency, total, 0L, 0L, "OPEN");
                }
        ).data();
    }

    @Override
    @Transactional
    public BillView applyWriteoff(ApplyWriteoffCmd cmd) {
        if (cmd.sources() == null || cmd.sources().isEmpty()) {
            throw new AccountingException(AccountingErrorCode.INVALID_ARGUMENT, "Writeoff sources must not be empty");
        }

        return idempotency.execute(
                cmd.tenantId(), "BILL_WRITEOFF_APPLY", cmd.idempotencyKey(), cmd, BillView.class,
                () -> {
                    Map<String, Object> bill = lockBlueBill(cmd.tenantId(), cmd.billId());
                    String status = (String) bill.get("status");
                    if (!"OPEN".equals(status) && !"PARTIAL".equals(status)) {
                        throw new AccountingException(AccountingErrorCode.INVALID_STATE, "Bill cannot be settled in status: " + status);
                    }

                    String billNo = (String) bill.get("bill_no");
                    String partyId = (String) bill.get("party_id");
                    String bizType = (String) bill.get("biz_type");
                    String bizOrderNo = (String) bill.get("biz_order_no");
                    String currency = ((String) bill.get("currency")).trim();
                    long totalMinor = ((Number) bill.get("total_minor")).longValue();
                    long settledMinor = ((Number) bill.get("settled_minor")).longValue();
                    long remaining = totalMinor - settledMinor;

                    long applySum = 0;
                    for (WriteoffSourceInput src : cmd.sources()) {
                        if (src.amountMinor() <= 0) {
                            throw new AccountingException(AccountingErrorCode.INVALID_ARGUMENT, "Writeoff source amount must be > 0");
                        }
                        if (!"COUPON".equalsIgnoreCase(src.sourceType())) {
                            applySum = Math.addExact(applySum, src.amountMinor());
                        }
                    }
                    if (applySum > remaining) {
                        throw new AccountingException(AccountingErrorCode.INVALID_ARGUMENT,
                                "Writeoff amount (" + applySum + ") exceeds bill open balance (" + remaining + ")");
                    }

                    Long writeoffRecordId = null;
                    if (applySum > 0) {
                        String woNo = noGenerator.nextNo(cmd.tenantId(), "WO");
                        writeoffRecordId = jdbc.queryForObject(
                                """
                                INSERT INTO acc_writeoff_record (
                                    tenant_id, writeoff_no, source_mode, reversal_of_id, bill_id, amount_minor, currency, status, memo
                                ) VALUES (?, ?, 'APPLY', NULL, ?, ?, ?, 'POSTED', ?)
                                RETURNING id
                                """,
                                Long.class,
                                cmd.tenantId(), woNo, cmd.billId(), applySum, currency, "Writeoff for bill " + billNo
                        );
                    }

                    for (WriteoffSourceInput src : cmd.sources()) {
                        String type = src.sourceType().trim().toUpperCase();
                        switch (type) {
                            case "ACCOUNT" -> {
                                AccountTxnView txn = accountService.debit(new AccountChangeCmd(
                                        cmd.tenantId(), partyId, src.sourceKey(),
                                        Money.of(src.amountMinor(), currency),
                                        "PAY", String.valueOf(cmd.billId()), "Writeoff bill " + billNo, null
                                ));
                                insertAllocation(cmd.tenantId(), cmd.billId(), null, writeoffRecordId, "ACCOUNT", txn.accountId(),
                                        "ACCOUNT:" + src.sourceKey(), "APPLY", currency, src.amountMinor(), "Account writeoff");
                            }
                            case "PAYMENT" -> {
                                long receiptId;
                                if (src.existingReceiptId() != null) {
                                    receiptId = src.existingReceiptId();
                                    jdbc.update("UPDATE acc_payment_receipt SET settled_minor = settled_minor + ? WHERE tenant_id = ? AND id = ?",
                                            src.amountMinor(), cmd.tenantId(), receiptId);
                                } else {
                                    PaymentReceiptView receipt = paymentService.recordPay(new RecordPayCmd(
                                            new BizContext(cmd.tenantId(), partyId, bizType, bizOrderNo),
                                            src.sourceKey(), Money.of(src.amountMinor(), currency),
                                            null, true, "Writeoff bill " + billNo, null, Map.of()
                                    ));
                                    receiptId = receipt.id();
                                }
                                insertAllocation(cmd.tenantId(), cmd.billId(), null, writeoffRecordId, "PAYMENT", receiptId,
                                        src.sourceKey().trim().toUpperCase(), "APPLY", currency, src.amountMinor(), "Payment writeoff");
                            }
                            case "COUPON" -> insertAllocation(cmd.tenantId(), cmd.billId(), null, writeoffRecordId, "COUPON", null,
                                    "COUPON:" + src.sourceKey(), "APPLY", currency, src.amountMinor(), "Coupon trace");
                            default -> throw new AccountingException(AccountingErrorCode.INVALID_ARGUMENT, "Unsupported sourceType: " + type);
                        }
                    }

                    long newSettled = settledMinor + applySum;
                    String newStatus = (newSettled == totalMinor) ? "PAID" : "PARTIAL";
                    jdbc.update(
                            "UPDATE acc_bill SET settled_minor = ?, status = ?, updated_at = now(), paid_at = CASE WHEN ? = 'PAID' THEN now() ELSE paid_at END WHERE id = ?",
                            newSettled, newStatus, newStatus, cmd.billId()
                    );

                    eventPublisher.publish(new AccountingEvent(
                            null, cmd.tenantId(), "WRITEOFF_APPLIED", "BILL", String.valueOf(cmd.billId()), currency,
                            Map.of("billNo", billNo, "appliedMinor", applySum, "newSettledMinor", newSettled, "status", newStatus)
                    ));

                    return new BillView(cmd.billId(), billNo, "BLUE", currency, totalMinor, newSettled,
                            ((Number) bill.get("refunded_minor")).longValue(), newStatus);
                }
        ).data();
    }

    @Override
    @Transactional
    public RedRefundView redRefundLine(RedRefundLineCmd cmd) {
        return idempotency.execute(
                cmd.tenantId(), "BILL_RED_REFUND", cmd.idempotencyKey(), cmd, RedRefundView.class,
                () -> {
                    Map<String, Object> orig = lockBlueBill(cmd.tenantId(), cmd.billId());
                    String origNo = (String) orig.get("bill_no");
                    String partyId = (String) orig.get("party_id");
                    String bizOrderNo = (String) orig.get("biz_order_no");
                    String currency = ((String) orig.get("currency")).trim();
                    long origTotal = ((Number) orig.get("total_minor")).longValue();
                    long origSettled = ((Number) orig.get("settled_minor")).longValue();
                    long origRefunded = ((Number) orig.get("refunded_minor")).longValue();

                    List<Map<String, Object>> lineRows = jdbc.queryForList(
                            "SELECT * FROM acc_bill_line WHERE id = ? AND bill_id = ? FOR UPDATE",
                            cmd.billLineId(), cmd.billId()
                    );
                    if (lineRows.isEmpty()) {
                        throw new AccountingException(AccountingErrorCode.NOT_FOUND, "Bill line not found: " + cmd.billLineId());
                    }
                    Map<String, Object> line = lineRows.get(0);
                    long lineNet = ((Number) line.get("net_minor")).longValue();
                    long lineRefunded = ((Number) line.get("refunded_minor")).longValue();
                    long lineRem = lineNet - lineRefunded;
                    long refundAmt = (cmd.refundMinor() == null) ? lineRem : cmd.refundMinor();

                    if (refundAmt <= 0 || refundAmt > lineRem) {
                        throw new AccountingException(AccountingErrorCode.REFUND_EXCEEDS_LIMIT,
                                "Refund amount (" + refundAmt + ") exceeds line remaining net (" + lineRem + ")");
                    }
                    boolean requireResetFirst = clearedBillRedPolicy == ClearedBillRedPolicy.REQUIRE_RESET_CLEARING;
                    if (requireResetFirst) {
                        if (origSettled > 0) {
                            throw new AccountingException(AccountingErrorCode.RESET_CLEARING_REQUIRED,
                                    "Bill has settled balance (" + origSettled + "); call resetClearing before issuing red bill under REQUIRE_RESET_CLEARING policy");
                        }
                        if (refundAmt > origTotal - origRefunded) {
                            throw new AccountingException(AccountingErrorCode.REFUND_EXCEEDS_LIMIT,
                                    "Refund amount exceeds bill open balance (" + (origTotal - origRefunded) + ")");
                        }
                    } else if (refundAmt > origSettled) {
                        throw new AccountingException(AccountingErrorCode.REFUND_EXCEEDS_LIMIT,
                                "Refund amount exceeds bill settled balance (" + origSettled + ")");
                    }

                    long lineTax = ((Number) line.get("tax_minor")).longValue();
                    long redTax = (lineNet > 0 && lineTax > 0) ? Math.round((double) lineTax * refundAmt / lineNet) : 0L;

                    // 1. Issue RED bill (original BLUE bill total_minor remains frozen)
                    String redNo = noGenerator.nextNo(cmd.tenantId(), "R-REF");
                    String reason = (cmd.reason() == null || cmd.reason().isBlank()) ? "Line red refund" : cmd.reason().trim();
                    long redBillId = jdbc.queryForObject(
                            """
                            INSERT INTO acc_bill (
                                tenant_id, bill_no, party_id, biz_type, biz_order_no,
                                entry_type, original_bill_id, currency,
                                subtotal_minor, discount_minor, total_minor, tax_minor, settled_minor, refunded_minor,
                                status, memo, paid_at
                            ) VALUES (?, ?, ?, 'PARTIAL_REFUND', ?, 'RED', ?, ?, ?, 0, ?, ?, ?, 0, 'PAID', ?, now())
                            RETURNING id
                            """,
                            Long.class,
                            cmd.tenantId(), redNo, partyId, bizOrderNo, cmd.billId(), currency,
                            refundAmt, refundAmt, redTax, refundAmt, "Red bill for " + origNo + ": " + reason
                    );

                    jdbc.update(
                            """
                            INSERT INTO acc_bill_line (
                                bill_id, line_no, original_line_id, item_type, item_code, item_name,
                                quantity, unit_price_minor, amount_minor, discount_minor, net_minor, tax_minor
                            ) VALUES (?, 1, ?, ?, ?, ?, 1, ?, ?, 0, ?, ?)
                            """,
                            redBillId, cmd.billLineId(), line.get("item_type"), line.get("item_code"),
                            "RED:" + line.get("item_name"), refundAmt, refundAmt, refundAmt, redTax
                    );

                    // 2. Under AUTO_REVERSE_ALLOCATION, dismantle net PAYMENT & ACCOUNT allocations by RefundPriorityStrategy
                    if (!requireResetFirst) {
                        List<Map<String, Object>> sources = jdbc.queryForList(
                                """
                                SELECT source_type, source_id, source_label,
                                       SUM(CASE WHEN direction = 'APPLY' THEN amount_minor ELSE -amount_minor END) AS net_minor
                                  FROM acc_writeoff_allocation
                                 WHERE tenant_id = ? AND bill_id = ? AND source_type IN ('PAYMENT', 'ACCOUNT')
                                 GROUP BY source_type, source_id, source_label
                                HAVING SUM(CASE WHEN direction = 'APPLY' THEN amount_minor ELSE -amount_minor END) > 0
                                """,
                                cmd.tenantId(), cmd.billId()
                        );
                        sources.sort(Comparator.comparingInt(m ->
                                refundPriorityStrategy.priorityOf((String) m.get("source_type"), (String) m.get("source_label"))));

                        long remainingToRefund = refundAmt;
                        for (Map<String, Object> src : sources) {
                            if (remainingToRefund <= 0) break;
                            long avail = ((Number) src.get("net_minor")).longValue();
                            long piece = Math.min(avail, remainingToRefund);
                            String srcType = (String) src.get("source_type");
                            long srcId = ((Number) src.get("source_id")).longValue();
                            String srcLabel = (String) src.get("source_label");

                            insertAllocation(cmd.tenantId(), cmd.billId(), redBillId, null, srcType, srcId, srcLabel,
                                    "REVERSAL", currency, piece, "Red bill " + redNo + " reversal");

                            if ("PAYMENT".equals(srcType)) {
                                paymentService.refund(new RefundPaymentCmd(
                                        cmd.tenantId(), srcId, Money.of(piece, currency), "Red bill " + redNo, null
                                ));
                            } else {
                                String accType = srcLabel.replace("ACCOUNT:", "");
                                accountService.credit(new AccountChangeCmd(
                                        cmd.tenantId(), partyId, accType, Money.of(piece, currency),
                                        "REFUND", String.valueOf(redBillId), "Red bill refund " + redNo, null
                                ));
                            }
                            remainingToRefund -= piece;
                        }
                        if (remainingToRefund > 0) {
                            throw new AccountingException(AccountingErrorCode.INVALID_STATE,
                                    "Insufficient refundable writeoff allocations, shortfall=" + remainingToRefund);
                        }
                    }

                    // 3. Update projection fields on original line & bill
                    jdbc.update("UPDATE acc_bill_line SET refunded_minor = refunded_minor + ? WHERE id = ?", refundAmt, cmd.billLineId());
                    long newRefunded = origRefunded + refundAmt;
                    long newSettled = requireResetFirst ? origSettled : origSettled - refundAmt;
                    String newStatus = (newRefunded >= origTotal) ? "REFUNDED" : "PARTIAL_REFUND";
                    jdbc.update(
                            "UPDATE acc_bill SET refunded_minor = ?, settled_minor = ?, status = ?, updated_at = now() WHERE id = ?",
                            newRefunded, newSettled, newStatus, cmd.billId()
                    );

                    eventPublisher.publish(new AccountingEvent(
                            null, cmd.tenantId(), "RED_BILL_ISSUED", "BILL", String.valueOf(redBillId), currency,
                            Map.of("billId", cmd.billId(), "redBillId", redBillId, "redBillNo", redNo,
                                    "partyId", partyId, "originalBillId", cmd.billId(),
                                    "refundedMinor", refundAmt, "taxMinor", redTax, "origStatus", newStatus)
                    ));

                    return new RedRefundView(redBillId, redNo, refundAmt, newStatus);
                }
        ).data();
    }

    @Override
    @Transactional
    public void resetClearing(ResetClearingCmd cmd) {
        idempotency.execute(
                cmd.tenantId(), "BILL_RESET_CLEARING", cmd.idempotencyKey(), cmd, Boolean.class,
                () -> {
                    Map<String, Object> orig = lockBlueBill(cmd.tenantId(), cmd.billId());
                    String currency = ((String) orig.get("currency")).trim();
                    long origSettled = ((Number) orig.get("settled_minor")).longValue();
                    if (origSettled <= 0) {
                        throw new AccountingException(AccountingErrorCode.INVALID_STATE, "Bill has no settled amount to reset");
                    }

                    List<Map<String, Object>> sources = jdbc.queryForList(
                            """
                            SELECT source_type, source_id, source_label,
                                   SUM(CASE WHEN direction = 'APPLY' THEN amount_minor ELSE -amount_minor END) AS net_minor
                              FROM acc_writeoff_allocation
                             WHERE tenant_id = ? AND bill_id = ? AND source_type IN ('PAYMENT', 'ACCOUNT')
                             GROUP BY source_type, source_id, source_label
                            HAVING SUM(CASE WHEN direction = 'APPLY' THEN amount_minor ELSE -amount_minor END) > 0
                            """,
                            cmd.tenantId(), cmd.billId()
                    );

                    for (Map<String, Object> src : sources) {
                        long net = ((Number) src.get("net_minor")).longValue();
                        String srcType = (String) src.get("source_type");
                        long srcId = ((Number) src.get("source_id")).longValue();
                        String srcLabel = (String) src.get("source_label");
                        insertAllocation(cmd.tenantId(), cmd.billId(), null, null, srcType, srcId, srcLabel,
                                "REVERSAL", currency, net, "Reset clearing (FBRA): " + cmd.reason());
                        if ("PAYMENT".equals(srcType)) {
                            jdbc.update("UPDATE acc_payment_receipt SET settled_minor = settled_minor - ? WHERE id = ?", net, srcId);
                        }
                    }

                    jdbc.update("UPDATE acc_writeoff_record SET status = 'REVERSED' WHERE tenant_id = ? AND bill_id = ? AND source_mode = 'APPLY' AND status = 'POSTED'",
                            cmd.tenantId(), cmd.billId());
                    jdbc.update("UPDATE acc_bill SET settled_minor = 0, status = 'OPEN', paid_at = NULL, updated_at = now() WHERE id = ?", cmd.billId());

                    eventPublisher.publish(new AccountingEvent(
                            null, cmd.tenantId(), "WRITEOFF_REVERSED", "BILL", String.valueOf(cmd.billId()), currency,
                            Map.of("billId", cmd.billId(), "reversedMinor", origSettled, "reason", cmd.reason() == null ? "" : cmd.reason())
                    ));
                    if (auditRecorder != null) {
                        auditRecorder.record(new AuditEntry(
                                cmd.tenantId(), "BILL", String.valueOf(cmd.billId()), "RESET_CLEARING",
                                String.valueOf(orig.get("status")), "OPEN", null, null,
                                Map.of("reversedMinor", origSettled, "reason", cmd.reason() == null ? "" : cmd.reason())
                        ));
                    }
                    return Boolean.TRUE;
                }
        );
    }

    @Override
    @Transactional
    public void resetClearingByRecord(ResetClearingByRecordCmd cmd) {
        idempotency.execute(
                cmd.tenantId(), "BILL_RESET_CLEARING_RECORD", cmd.idempotencyKey(), cmd, Boolean.class,
                () -> {
                    List<Map<String, Object>> recRows = jdbc.queryForList(
                            "SELECT * FROM acc_writeoff_record WHERE tenant_id = ? AND id = ? FOR UPDATE",
                            cmd.tenantId(), cmd.writeoffRecordId()
                    );
                    if (recRows.isEmpty()) {
                        throw new AccountingException(AccountingErrorCode.NOT_FOUND, "Writeoff record not found: " + cmd.writeoffRecordId());
                    }
                    Map<String, Object> rec = recRows.get(0);
                    if (!"APPLY".equals(rec.get("source_mode")) || !"POSTED".equals(rec.get("status"))) {
                        throw new AccountingException(AccountingErrorCode.INVALID_STATE,
                                "Only POSTED APPLY writeoff record can be reset: " + cmd.writeoffRecordId());
                    }
                    long billId = ((Number) rec.get("bill_id")).longValue();
                    long recordAmt = ((Number) rec.get("amount_minor")).longValue();
                    String currency = ((String) rec.get("currency")).trim();

                    Map<String, Object> orig = lockBlueBill(cmd.tenantId(), billId);
                    String partyId = (String) orig.get("party_id");
                    long origSettled = ((Number) orig.get("settled_minor")).longValue();

                    String revNo = noGenerator.nextNo(cmd.tenantId(), "WO-REV");
                    long revRecordId = jdbc.queryForObject(
                            """
                            INSERT INTO acc_writeoff_record (
                                tenant_id, writeoff_no, source_mode, reversal_of_id, bill_id, amount_minor, currency, status, memo
                            ) VALUES (?, ?, 'REVERSAL', ?, ?, ?, ?, 'POSTED', ?)
                            RETURNING id
                            """,
                            Long.class,
                            cmd.tenantId(), revNo, cmd.writeoffRecordId(), billId, recordAmt, currency,
                            "Reset clearing record " + rec.get("writeoff_no") + ": " + cmd.reason()
                    );

                    List<Map<String, Object>> allocs = jdbc.queryForList(
                            """
                            SELECT source_type, source_id, source_label, amount_minor
                              FROM acc_writeoff_allocation
                             WHERE tenant_id = ? AND writeoff_record_id = ? AND direction = 'APPLY'
                               AND source_type IN ('PAYMENT', 'ACCOUNT')
                             ORDER BY id
                            """,
                            cmd.tenantId(), cmd.writeoffRecordId()
                    );
                    for (Map<String, Object> a : allocs) {
                        String srcType = (String) a.get("source_type");
                        long srcId = ((Number) a.get("source_id")).longValue();
                        String srcLabel = (String) a.get("source_label");
                        long amt = ((Number) a.get("amount_minor")).longValue();

                        insertAllocation(cmd.tenantId(), billId, null, revRecordId, srcType, srcId, srcLabel,
                                "REVERSAL", currency, amt, "Reset clearing (FBRA) " + revNo);
                        if ("PAYMENT".equals(srcType)) {
                            jdbc.update("UPDATE acc_payment_receipt SET settled_minor = settled_minor - ? WHERE id = ?", amt, srcId);
                        } else if ("ACCOUNT".equals(srcType)) {
                            String accType = srcLabel.replace("ACCOUNT:", "");
                            accountService.credit(new AccountChangeCmd(
                                    cmd.tenantId(), partyId, accType, Money.of(amt, currency),
                                    "REFUND", String.valueOf(revRecordId), "Reset clearing " + revNo, null
                            ));
                        }
                    }

                    jdbc.update("UPDATE acc_writeoff_record SET status = 'REVERSED' WHERE id = ?", cmd.writeoffRecordId());
                    long newSettled = Math.max(0L, origSettled - recordAmt);
                    String newStatus = (newSettled == 0L) ? "OPEN" : "PARTIAL";
                    jdbc.update(
                            "UPDATE acc_bill SET settled_minor = ?, status = ?, paid_at = NULL, updated_at = now() WHERE id = ?",
                            newSettled, newStatus, billId
                    );

                    eventPublisher.publish(new AccountingEvent(
                            null, cmd.tenantId(), "WRITEOFF_REVERSED", "BILL", String.valueOf(billId), currency,
                            Map.of("billId", billId, "writeoffRecordId", cmd.writeoffRecordId(),
                                    "reversalRecordId", revRecordId, "reversedMinor", recordAmt)
                    ));
                    if (auditRecorder != null) {
                        auditRecorder.record(new AuditEntry(
                                cmd.tenantId(), "WRITEOFF_RECORD", String.valueOf(cmd.writeoffRecordId()), "RESET_CLEARING_RECORD",
                                "POSTED", "REVERSED", null, null,
                                Map.of("billId", billId, "reversalRecordId", revRecordId, "reversedMinor", recordAmt)
                        ));
                    }
                    return Boolean.TRUE;
                }
        );
    }

    @Override
    public List<WriteoffRecordView> listWriteoffRecords(String tenantId, long billId) {
        return jdbc.query(
                """
                SELECT id, writeoff_no, source_mode, reversal_of_id, bill_id, amount_minor, currency, status, memo
                  FROM acc_writeoff_record
                 WHERE tenant_id = ? AND bill_id = ?
                 ORDER BY id DESC
                """,
                (rs, rowNum) -> new WriteoffRecordView(
                        rs.getLong("id"),
                        rs.getString("writeoff_no"),
                        rs.getString("source_mode"),
                        (Long) rs.getObject("reversal_of_id"),
                        rs.getLong("bill_id"),
                        rs.getLong("amount_minor"),
                        rs.getString("currency").trim(),
                        rs.getString("status"),
                        rs.getString("memo")
                ),
                tenantId, billId
        );
    }

    private Map<String, Object> lockBlueBill(String tenantId, long billId) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT * FROM acc_bill WHERE tenant_id = ? AND id = ? FOR UPDATE",
                tenantId, billId
        );
        if (rows.isEmpty()) {
            throw new AccountingException(AccountingErrorCode.NOT_FOUND, "Bill not found: " + billId);
        }
        Map<String, Object> bill = rows.get(0);
        if (!"BLUE".equals(bill.get("entry_type"))) {
            throw new AccountingException(AccountingErrorCode.INVALID_STATE, "Operation only allowed on BLUE bill; red-on-red chain forbidden");
        }
        return bill;
    }

    private void insertAllocation(
            String tenantId, long billId, Long redBillId, Long writeoffRecordId, String sourceType, Long sourceId,
            String sourceLabel, String direction, String currency, long amountMinor, String memo
    ) {
        jdbc.update(
                """
                INSERT INTO acc_writeoff_allocation (
                    tenant_id, bill_id, red_bill_id, writeoff_record_id, source_type, source_id, source_label,
                    direction, currency, amount_minor, memo
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                tenantId, billId, redBillId, writeoffRecordId, sourceType, sourceId, sourceLabel, direction, currency, amountMinor, memo
        );
    }

    private String toJson(Map<String, Object> meta) {
        if (meta == null || meta.isEmpty()) {
            return "{}";
        }
        try {
            return mapper.writeValueAsString(meta);
        } catch (Exception e) {
            throw new AccountingException(AccountingErrorCode.SERIALIZATION_ERROR, "Failed to serialize bizMeta", e);
        }
    }
}
