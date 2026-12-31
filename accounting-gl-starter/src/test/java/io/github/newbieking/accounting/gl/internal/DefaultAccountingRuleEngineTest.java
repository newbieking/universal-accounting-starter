package io.github.newbieking.accounting.gl.internal;

import io.github.newbieking.accounting.core.spi.AccountingEventPublisher.AccountingEvent;
import io.github.newbieking.accounting.gl.spi.AccountingRuleEngine.GlEntrySpec;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class DefaultAccountingRuleEngineTest {

    private final DefaultAccountingRuleEngine engine = new DefaultAccountingRuleEngine();

    @Test
    void happyPathPlusPartialRedRefundBalancesEveryAccount() {
        List<AccountingEvent> events = List.of(
                // 1. Happy path: Blue bill 150.00 = WECHAT 50.00 + Account (BONUS 20 + PRINCIPAL 80) 100.00
                ev("BILL_ISSUED", Map.of("billNo", "B-1", "totalMinor", 15000L)),
                ev("PAYMENT_SETTLED", Map.of("channel", "WECHAT", "amountMinor", 5000L)),
                ev("ACCOUNT_DEBITED", Map.of("refType", "PAY", "accountType", "BONUS", "amountMinor", 2000L)),
                ev("ACCOUNT_DEBITED", Map.of("refType", "PAY", "accountType", "CASH_PRINCIPAL", "amountMinor", 8000L)),
                // 2. Partial red refund 90.00 = WECHAT refund 50.00 + CASH_PRINCIPAL refund 40.00
                ev("RED_BILL_ISSUED", Map.of("redBillNo", "R-1", "refundedMinor", 9000L)),
                ev("PAYMENT_REFUNDED", Map.of("channel", "WECHAT", "amountMinor", 5000L)),
                ev("ACCOUNT_CREDITED", Map.of("refType", "REFUND", "accountType", "CASH_PRINCIPAL", "amountMinor", 4000L))
        );

        Map<String, Long> netDebitMinusCredit = new HashMap<>();
        List<GlEntrySpec> allEntries = new ArrayList<>();

        for (AccountingEvent e : events) {
            List<GlEntrySpec> entries = engine.resolveEntries(e);
            assertFalse(entries.isEmpty(), "Expected GL entries for " + e.eventType());

            long debit = entries.stream().filter(x -> "DEBIT".equals(x.side())).mapToLong(GlEntrySpec::amountMinor).sum();
            long credit = entries.stream().filter(x -> "CREDIT".equals(x.side())).mapToLong(GlEntrySpec::amountMinor).sum();
            assertEquals(debit, credit, "Voucher must balance for " + e.eventType());

            allEntries.addAll(entries);
            for (GlEntrySpec entry : entries) {
                long signed = "DEBIT".equals(entry.side()) ? entry.amountMinor() : -entry.amountMinor();
                netDebitMinusCredit.merge(entry.accountCode(), signed, Long::sum);
            }
        }

        // 1122 AR nets to 0 (settled)
        assertEquals(0L, netDebitMinusCredit.get(DefaultAccountingRuleEngine.ACCT_AR));
        // 6001 Revenue nets to -6000 (credit balance 60.00 remaining)
        assertEquals(-6000L, netDebitMinusCredit.get(DefaultAccountingRuleEngine.ACCT_REVENUE));
        // 1002 Bank nets to 0 (50 paid - 50 refunded)
        assertEquals(0L, netDebitMinusCredit.get(DefaultAccountingRuleEngine.ACCT_BANK));
        // 2202 Prepayment nets to +6000 debit (100 consumed - 40 restored = 60 net consumption)
        assertEquals(6000L, netDebitMinusCredit.get(DefaultAccountingRuleEngine.ACCT_PREPAYMENT));
        assertEquals(14, allEntries.size());
    }

    @Test
    void topupBonusDebitsMarketingExpenseAndCreditsPrepayment() {
        List<GlEntrySpec> entries = engine.resolveEntries(
                ev("ACCOUNT_CREDITED", Map.of("refType", "TOPUP_BONUS", "accountType", "BONUS", "amountMinor", 2000L))
        );
        assertEquals(2, entries.size());
        assertEquals(DefaultAccountingRuleEngine.ACCT_MARKETING_EXPENSE, entries.get(0).accountCode());
        assertEquals("DEBIT", entries.get(0).side());
        assertEquals(2000L, entries.get(0).amountMinor());
        assertEquals(DefaultAccountingRuleEngine.ACCT_PREPAYMENT, entries.get(1).accountCode());
        assertEquals("CREDIT", entries.get(1).side());
        assertEquals(2000L, entries.get(1).amountMinor());
    }

    private AccountingEvent ev(String type, Map<String, Object> payload) {
        return new AccountingEvent("evt-" + type, "tenant-1", type, "BILL", "1", "CNY", payload);
    }
}
