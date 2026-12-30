package io.github.newbieking.accounting.writeoff.internal;

import io.github.newbieking.accounting.writeoff.api.AccountingReconciliationService;
import org.springframework.jdbc.core.JdbcTemplate;

import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.OffsetDateTime;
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
    public DriftHealthReport checkIncrementalDrift(String tenantId, OffsetDateTime updatedSince) {
        Timestamp since = Timestamp.from(updatedSince.toInstant());
        Long billDrift = jdbc.queryForObject(
                """
                SELECT COUNT(*)
                  FROM acc_bill b
                  LEFT JOIN (
                      SELECT bill_id,
                             SUM(CASE WHEN direction = 'APPLY' THEN amount_minor ELSE -amount_minor END) AS expected_settled
                        FROM acc_writeoff_allocation
                       WHERE tenant_id = ? AND source_type IN ('PAYMENT', 'ACCOUNT')
                         AND bill_id IN (
                             SELECT id FROM acc_bill WHERE tenant_id = ? AND entry_type = 'BLUE' AND updated_at >= ?
                         )
                       GROUP BY bill_id
                  ) a ON a.bill_id = b.id
                 WHERE b.tenant_id = ? AND b.entry_type = 'BLUE' AND b.updated_at >= ?
                   AND b.settled_minor <> COALESCE(a.expected_settled, 0)
                """,
                Long.class, tenantId, tenantId, since, tenantId, since
        );
        Long accountDrift = jdbc.queryForObject(
                """
                SELECT COUNT(*)
                  FROM acc_source_account s
                  LEFT JOIN (
                      SELECT account_id,
                             SUM(CASE WHEN direction = 'CREDIT' THEN amount_minor ELSE -amount_minor END) AS expected_balance
                        FROM acc_account_transaction
                       WHERE tenant_id = ?
                         AND account_id IN (
                             SELECT id FROM acc_source_account WHERE tenant_id = ? AND updated_at >= ?
                         )
                       GROUP BY account_id
                  ) t ON t.account_id = s.id
                 WHERE s.tenant_id = ? AND s.updated_at >= ?
                   AND s.available_minor <> COALESCE(t.expected_balance, 0)
                """,
                Long.class, tenantId, tenantId, since, tenantId, since
        );
        return new DriftHealthReport(
                tenantId,
                billDrift == null ? 0L : billDrift,
                accountDrift == null ? 0L : accountDrift
        );
    }

    @Override
    public List<T1FinanceSummaryRow> queryT1Summary(String tenantId, String bizDate) {
        LocalDate date = LocalDate.parse(bizDate);
        return jdbc.query(
                """
                SELECT biz_date::text AS biz_date, currency, accounting_item, dimension, net_minor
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
                tenantId, date
        );
    }
}
