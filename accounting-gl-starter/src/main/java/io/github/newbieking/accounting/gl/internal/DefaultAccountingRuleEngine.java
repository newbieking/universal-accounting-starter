package io.github.newbieking.accounting.gl.internal;

import io.github.newbieking.accounting.core.spi.AccountingEventPublisher.AccountingEvent;
import io.github.newbieking.accounting.gl.spi.AccountingRuleEngine;

import java.util.List;
import java.util.Map;

/**
 * Default Chinese enterprise accounting rule engine (simplified tax-exclusive double-entry mapping).
 * Chart of Accounts:
 *   1002 Bank / External Channel Deposit
 *   1122 Accounts Receivable (Control Account)
 *   2202 Unearned Revenue / Customer Prepayment
 *   6001 Main Operating Revenue
 */
public class DefaultAccountingRuleEngine implements AccountingRuleEngine {

    public static final String ACCT_BANK = "1002";
    public static final String ACCT_AR = "1122";
    public static final String ACCT_PREPAYMENT = "2202";
    public static final String ACCT_REVENUE = "6001";

    @Override
    public List<GlEntrySpec> resolveEntries(AccountingEvent event) {
        Map<String, Object> p = event.payload();
        return switch (event.eventType()) {
            case "BILL_ISSUED" -> {
                long total = longVal(p, "totalMinor");
                if (total <= 0) yield List.of();
                yield List.of(
                        new GlEntrySpec(ACCT_AR, "DEBIT", total, "Confirm blue bill " + p.get("billNo")),
                        new GlEntrySpec(ACCT_REVENUE, "CREDIT", total, "Recognize revenue " + p.get("billNo"))
                );
            }
            case "RED_BILL_ISSUED" -> {
                long refunded = longVal(p, "refundedMinor");
                if (refunded <= 0) yield List.of();
                yield List.of(
                        new GlEntrySpec(ACCT_REVENUE, "DEBIT", refunded, "Red bill revenue reversal " + p.get("redBillNo")),
                        new GlEntrySpec(ACCT_AR, "CREDIT", refunded, "Red bill AR reversal " + p.get("redBillNo"))
                );
            }
            case "PAYMENT_SETTLED" -> {
                long amt = longVal(p, "amountMinor");
                if (amt <= 0) yield List.of();
                yield List.of(
                        new GlEntrySpec(ACCT_BANK, "DEBIT", amt, "External payment " + p.get("channel")),
                        new GlEntrySpec(ACCT_AR, "CREDIT", amt, "Clear AR via " + p.get("channel"))
                );
            }
            case "PAYMENT_REFUNDED" -> {
                long amt = longVal(p, "amountMinor");
                if (amt <= 0) yield List.of();
                yield List.of(
                        new GlEntrySpec(ACCT_AR, "DEBIT", amt, "Refund AR restore " + p.get("channel")),
                        new GlEntrySpec(ACCT_BANK, "CREDIT", amt, "External refund " + p.get("channel"))
                );
            }
            case "ACCOUNT_DEBITED" -> {
                if (!"PAY".equals(p.get("refType"))) yield List.of();
                long amt = longVal(p, "amountMinor");
                if (amt <= 0) yield List.of();
                yield List.of(
                        new GlEntrySpec(ACCT_PREPAYMENT, "DEBIT", amt, "Account prepayment writeoff " + p.get("accountType")),
                        new GlEntrySpec(ACCT_AR, "CREDIT", amt, "Clear AR via account " + p.get("accountType"))
                );
            }
            case "ACCOUNT_CREDITED" -> {
                long amt = longVal(p, "amountMinor");
                if (amt <= 0) yield List.of();
                String refType = String.valueOf(p.get("refType"));
                if ("REFUND".equals(refType)) {
                    yield List.of(
                            new GlEntrySpec(ACCT_AR, "DEBIT", amt, "Red refund to account " + p.get("accountType")),
                            new GlEntrySpec(ACCT_PREPAYMENT, "CREDIT", amt, "Restore prepayment " + p.get("accountType"))
                    );
                }
                if ("TOPUP".equals(refType)) {
                    yield List.of(
                            new GlEntrySpec(ACCT_BANK, "DEBIT", amt, "Customer topup " + p.get("accountType")),
                            new GlEntrySpec(ACCT_PREPAYMENT, "CREDIT", amt, "Record prepayment liability")
                    );
                }
                yield List.of();
            }
            default -> List.of();
        };
    }

    private long longVal(Map<String, Object> payload, String key) {
        Object v = payload.get(key);
        return (v instanceof Number n) ? n.longValue() : 0L;
    }
}
