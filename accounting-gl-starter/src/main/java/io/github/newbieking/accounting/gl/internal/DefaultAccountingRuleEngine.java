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
    public static final String ACCT_OUTPUT_TAX = "222101";
    public static final String ACCT_REVENUE = "6001";
    public static final String ACCT_MARKETING_EXPENSE = "6601";

    @Override
    public List<GlEntrySpec> resolveEntries(AccountingEvent event) {
        Map<String, Object> p = event.payload();
        String partyId = strVal(p, "partyId");
        Long billId = resolveBillId(event, p);
        return switch (event.eventType()) {
            case "BILL_ISSUED" -> {
                long total = longVal(p, "totalMinor");
                if (total <= 0) yield List.of();
                long tax = longVal(p, "taxMinor");
                long net = total - tax;
                if (tax > 0) {
                    yield List.of(
                            new GlEntrySpec(ACCT_AR, "DEBIT", total, "Confirm blue bill " + p.get("billNo"), partyId, billId),
                            new GlEntrySpec(ACCT_REVENUE, "CREDIT", net, "Recognize net revenue " + p.get("billNo"), partyId, billId),
                            new GlEntrySpec(ACCT_OUTPUT_TAX, "CREDIT", tax, "Recognize output VAT " + p.get("billNo"), partyId, billId)
                    );
                }
                yield List.of(
                        new GlEntrySpec(ACCT_AR, "DEBIT", total, "Confirm blue bill " + p.get("billNo"), partyId, billId),
                        new GlEntrySpec(ACCT_REVENUE, "CREDIT", total, "Recognize revenue " + p.get("billNo"), partyId, billId)
                );
            }
            case "RED_BILL_ISSUED" -> {
                long refunded = longVal(p, "refundedMinor");
                if (refunded <= 0) yield List.of();
                long tax = longVal(p, "taxMinor");
                long net = refunded - tax;
                if (tax > 0) {
                    yield List.of(
                            new GlEntrySpec(ACCT_REVENUE, "DEBIT", net, "Red bill net revenue reversal " + p.get("redBillNo"), partyId, billId),
                            new GlEntrySpec(ACCT_OUTPUT_TAX, "DEBIT", tax, "Red bill output VAT reversal " + p.get("redBillNo"), partyId, billId),
                            new GlEntrySpec(ACCT_AR, "CREDIT", refunded, "Red bill AR reversal " + p.get("redBillNo"), partyId, billId)
                    );
                }
                yield List.of(
                        new GlEntrySpec(ACCT_REVENUE, "DEBIT", refunded, "Red bill revenue reversal " + p.get("redBillNo"), partyId, billId),
                        new GlEntrySpec(ACCT_AR, "CREDIT", refunded, "Red bill AR reversal " + p.get("redBillNo"), partyId, billId)
                );
            }
            case "PAYMENT_SETTLED" -> {
                long amt = longVal(p, "amountMinor");
                if (amt <= 0) yield List.of();
                yield List.of(
                        new GlEntrySpec(ACCT_BANK, "DEBIT", amt, "External payment " + p.get("channel"), partyId, billId),
                        new GlEntrySpec(ACCT_AR, "CREDIT", amt, "Clear AR via " + p.get("channel"), partyId, billId)
                );
            }
            case "PAYMENT_REFUNDED" -> {
                long amt = longVal(p, "amountMinor");
                if (amt <= 0) yield List.of();
                yield List.of(
                        new GlEntrySpec(ACCT_AR, "DEBIT", amt, "Refund AR restore " + p.get("channel"), partyId, billId),
                        new GlEntrySpec(ACCT_BANK, "CREDIT", amt, "External refund " + p.get("channel"), partyId, billId)
                );
            }
            case "ACCOUNT_DEBITED" -> {
                if (!"PAY".equals(p.get("refType"))) yield List.of();
                long amt = longVal(p, "amountMinor");
                if (amt <= 0) yield List.of();
                yield List.of(
                        new GlEntrySpec(ACCT_PREPAYMENT, "DEBIT", amt, "Account prepayment writeoff " + p.get("accountType"), partyId, billId),
                        new GlEntrySpec(ACCT_AR, "CREDIT", amt, "Clear AR via account " + p.get("accountType"), partyId, billId)
                );
            }
            case "ACCOUNT_CREDITED" -> {
                long amt = longVal(p, "amountMinor");
                if (amt <= 0) yield List.of();
                String refType = String.valueOf(p.get("refType"));
                if ("REFUND".equals(refType)) {
                    yield List.of(
                            new GlEntrySpec(ACCT_AR, "DEBIT", amt, "Red refund to account " + p.get("accountType"), partyId, billId),
                            new GlEntrySpec(ACCT_PREPAYMENT, "CREDIT", amt, "Restore prepayment " + p.get("accountType"), partyId, billId)
                    );
                }
                if ("TOPUP".equals(refType)) {
                    yield List.of(
                            new GlEntrySpec(ACCT_BANK, "DEBIT", amt, "Customer topup " + p.get("accountType"), partyId, billId),
                            new GlEntrySpec(ACCT_PREPAYMENT, "CREDIT", amt, "Record prepayment liability", partyId, billId)
                    );
                }
                if ("TOPUP_BONUS".equals(refType)) {
                    yield List.of(
                            new GlEntrySpec(ACCT_MARKETING_EXPENSE, "DEBIT", amt, "Marketing bonus expense " + p.get("accountType"), partyId, billId),
                            new GlEntrySpec(ACCT_PREPAYMENT, "CREDIT", amt, "Record bonus prepayment liability", partyId, billId)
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

    private String strVal(Map<String, Object> payload, String key) {
        Object v = payload.get(key);
        return v == null ? null : String.valueOf(v);
    }

    private Long resolveBillId(AccountingEvent event, Map<String, Object> payload) {
        Object explicit = payload.get("billId");
        if (explicit instanceof Number n) {
            return n.longValue();
        }
        if ("BILL".equals(event.aggregateType()) && event.aggregateId() != null) {
            try {
                return Long.parseLong(event.aggregateId());
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }
}
