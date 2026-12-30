package io.github.newbieking.accounting.writeoff.internal;

import io.github.newbieking.accounting.writeoff.api.AccountingReconciliationService;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;

public class JdbcAccountingReconciliationService implements AccountingReconciliationService {

    private final JdbcTemplate jdbc;

    public JdbcAccountingReconciliationService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public DriftHealthReport checkProjectionDrift(String tenantId) {
        Long billDrift = jdbc.queryForObject(
                "SELECT COUNT(*) FROM v_acc_bill_projection_check WHERE tenant_id = ?",
                Long.class, tenantId
        );
        Long accountDrift = jdbc.queryForObject(
                "SELECT COUNT(*) FROM v_acc_account_projection_check WHERE tenant_id = ?",
                Long.class, tenantId
        );
        return new DriftHealthReport(
                tenantId,
                billDrift == null ? 0L : billDrift,
                accountDrift == null ? 0L : accountDrift
        );
    }

    @Override
    public List<T1FinanceSummaryRow> queryT1Summary(String tenantId, String bizDate) {
        return jdbc.query(
                """
                SELECT biz_date, currency, accounting_item, dimension, net_minor
                  FROM v_acc_t1_finance_summary
                 WHERE tenant_id = ? AND biz_date = ?
                 ORDER BY currency, accounting_item, dimension
                """,
                (rs, i) -> new T1FinanceSummaryRow(
                        rs.getString("biz_date"),
                        rs.getString("currency").trim(),
                        rs.getString("accounting_item"),
                        rs.getString("dimension"),
                        rs.getLong("net_minor")
                ),
                tenantId, bizDate
        );
    }
}
