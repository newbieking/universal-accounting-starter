package io.github.newbieking.accounting.gl.internal;

import io.github.newbieking.accounting.core.model.Money;
import io.github.newbieking.accounting.gl.api.GlReconciliationService;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;

public class JdbcGlReconciliationService implements GlReconciliationService {

    private final JdbcTemplate jdbc;

    public JdbcGlReconciliationService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public List<TrialBalanceRow> queryTrialBalance(String tenantId, String currency) {
        String cur = new Money(0, currency).currency();
        return jdbc.query(
                """
                SELECT account_code, account_name, category, normal_side, currency,
                       debit_total_minor, credit_total_minor, balance_minor
                  FROM v_acc_gl_trial_balance
                 WHERE tenant_id = ? AND currency = ?
                 ORDER BY account_code
                """,
                (rs, rowNum) -> new TrialBalanceRow(
                        rs.getString("account_code"),
                        rs.getString("account_name"),
                        rs.getString("category"),
                        rs.getString("normal_side"),
                        rs.getString("currency").trim(),
                        rs.getLong("debit_total_minor"),
                        rs.getLong("credit_total_minor"),
                        rs.getLong("balance_minor")
                ),
                tenantId, cur
        );
    }

    @Override
    public SubledgerTieOutReport checkSubledgerTieOut(String tenantId, String arAccountCode, String currency) {
        String cur = new Money(0, currency).currency();
        Long glAr = jdbc.queryForObject(
                """
                SELECT COALESCE(SUM(balance_minor), 0)
                  FROM v_acc_gl_trial_balance
                 WHERE tenant_id = ? AND account_code = ? AND currency = ?
                """,
                Long.class, tenantId, arAccountCode, cur
        );
        Long subledgerOpen = jdbc.queryForObject(
                """
                SELECT COALESCE(SUM(total_minor - settled_minor - refunded_minor), 0)
                  FROM acc_bill
                 WHERE tenant_id = ? AND currency = ? AND entry_type = 'BLUE' AND status <> 'VOID'
                """,
                Long.class, tenantId, cur
        );
        long glVal = glAr == null ? 0L : glAr;
        long subVal = subledgerOpen == null ? 0L : subledgerOpen;
        long diff = glVal - subVal;
        return new SubledgerTieOutReport(tenantId, arAccountCode, cur, glVal, subVal, diff, diff == 0L);
    }
}
