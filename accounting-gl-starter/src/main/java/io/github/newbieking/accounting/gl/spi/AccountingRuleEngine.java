package io.github.newbieking.accounting.gl.spi;

import io.github.newbieking.accounting.core.spi.AccountingEventPublisher.AccountingEvent;

import java.util.List;

/**
 * Maps an Outbox AccountingEvent into balanced double-entry GL lines (DEBIT == CREDIT).
 */
public interface AccountingRuleEngine {

    List<GlEntrySpec> resolveEntries(AccountingEvent event);

    record GlEntrySpec(
            String accountCode,
            String side,
            long amountMinor,
            String summary,
            String partyId,
            Long billId
    ) {
        public GlEntrySpec(String accountCode, String side, long amountMinor, String summary) {
            this(accountCode, side, amountMinor, summary, null, null);
        }
    }
}
