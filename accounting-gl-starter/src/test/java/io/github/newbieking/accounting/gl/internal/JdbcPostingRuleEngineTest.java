package io.github.newbieking.accounting.gl.internal;

import io.github.newbieking.accounting.core.spi.AccountingEventPublisher.AccountingEvent;
import io.github.newbieking.accounting.gl.internal.JdbcPostingRuleEngine.RuleLineTemplate;
import io.github.newbieking.accounting.gl.spi.AccountingRuleEngine.GlEntrySpec;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class JdbcPostingRuleEngineTest {

    @Test
    void appliesGrossNetTaxTemplatesBalanced() {
        AccountingEvent event = new AccountingEvent(
                "evt-1", "t1", "BILL_ISSUED", "BILL", "100", "CNY",
                Map.of("billId", 100L, "partyId", "CUST-1", "totalMinor", 11300L, "taxMinor", 1300L)
        );
        List<RuleLineTemplate> templates = List.of(
                new RuleLineTemplate(1, "DEBIT", "1122", "GROSS"),
                new RuleLineTemplate(2, "CREDIT", "6001", "NET"),
                new RuleLineTemplate(3, "CREDIT", "222101", "TAX")
        );

        List<GlEntrySpec> entries = JdbcPostingRuleEngine.applyTemplates(event, templates);
        assertEquals(3, entries.size());
        assertEquals(11300L, entries.get(0).amountMinor());
        assertEquals(10000L, entries.get(1).amountMinor());
        assertEquals(1300L, entries.get(2).amountMinor());
        assertEquals("CUST-1", entries.get(0).partyId());
        assertEquals(100L, entries.get(0).billId());
    }
}
