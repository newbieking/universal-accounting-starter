package io.github.newbieking.accounting.gl.internal;

import io.github.newbieking.accounting.core.spi.AccountingEventPublisher.AccountingEvent;
import io.github.newbieking.accounting.gl.spi.AccountingRuleEngine;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Database-backed configurable GL posting rule engine (reads acc_posting_rule & acc_posting_rule_line).
 * Falls back to delegate rule engine when no DB rule is configured for a given eventType.
 */
public class JdbcPostingRuleEngine implements AccountingRuleEngine {

    private final JdbcTemplate jdbc;
    private final AccountingRuleEngine fallback;

    public JdbcPostingRuleEngine(JdbcTemplate jdbc, AccountingRuleEngine fallback) {
        this.jdbc = jdbc;
        this.fallback = fallback;
    }

    public record RuleLineTemplate(int lineNo, String side, String accountCode, String amountSource) {}

    @Transactional
    public void saveRule(String tenantId, String ruleKey, String description, List<RuleLineTemplate> lines) {
        jdbc.update(
                """
                INSERT INTO acc_posting_rule (tenant_id, rule_key, description)
                VALUES (?, ?, ?)
                ON CONFLICT (tenant_id, rule_key) DO UPDATE SET description = EXCLUDED.description
                """,
                tenantId, ruleKey, description
        );
        jdbc.update("DELETE FROM acc_posting_rule_line WHERE tenant_id = ? AND rule_key = ?", tenantId, ruleKey);
        for (RuleLineTemplate line : lines) {
            jdbc.update(
                    """
                    INSERT INTO acc_posting_rule_line (tenant_id, rule_key, line_no, side, account_code, amount_source)
                    VALUES (?, ?, ?, ?, ?, ?)
                    """,
                    tenantId, ruleKey, line.lineNo(), line.side(), line.accountCode(), line.amountSource()
            );
        }
    }

    @Override
    public List<GlEntrySpec> resolveEntries(AccountingEvent event) {
        List<RuleLineTemplate> lines = jdbc.query(
                """
                SELECT line_no, side, account_code, amount_source
                  FROM acc_posting_rule_line
                 WHERE tenant_id = ? AND rule_key = ?
                 ORDER BY line_no
                """,
                (rs, rowNum) -> new RuleLineTemplate(
                        rs.getInt("line_no"),
                        rs.getString("side"),
                        rs.getString("account_code"),
                        rs.getString("amount_source")
                ),
                event.tenantId(), event.eventType()
        );
        if (lines.isEmpty()) {
            return fallback != null ? fallback.resolveEntries(event) : List.of();
        }
        return applyTemplates(event, lines);
    }

    static List<GlEntrySpec> applyTemplates(AccountingEvent event, List<RuleLineTemplate> templates) {
        Map<String, Object> p = event.payload();
        String partyId = p.get("partyId") == null ? null : String.valueOf(p.get("partyId"));
        Long billId = (p.get("billId") instanceof Number n) ? n.longValue() : null;

        long gross = firstPositive(p, "totalMinor", "refundedMinor", "amountMinor");
        long tax = longVal(p, "taxMinor");
        long discount = longVal(p, "discountMinor");
        long net = Math.max(0L, gross - tax);

        List<GlEntrySpec> result = new ArrayList<>();
        for (RuleLineTemplate tpl : templates) {
            long amt = switch (tpl.amountSource()) {
                case "GROSS" -> gross;
                case "NET" -> net;
                case "TAX" -> tax;
                case "DISCOUNT" -> discount;
                default -> 0L;
            };
            if (amt > 0) {
                result.add(new GlEntrySpec(
                        tpl.accountCode(), tpl.side(), amt,
                        event.eventType() + ":" + tpl.amountSource(), partyId, billId
                ));
            }
        }
        return result;
    }

    private static long firstPositive(Map<String, Object> p, String... keys) {
        for (String k : keys) {
            long v = longVal(p, k);
            if (v > 0) {
                return v;
            }
        }
        return 0L;
    }

    private static long longVal(Map<String, Object> p, String key) {
        Object v = p.get(key);
        return (v instanceof Number n) ? n.longValue() : 0L;
    }
}
