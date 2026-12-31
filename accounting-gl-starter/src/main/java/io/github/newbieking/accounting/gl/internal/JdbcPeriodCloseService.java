package io.github.newbieking.accounting.gl.internal;

import io.github.newbieking.accounting.core.exception.AccountingErrorCode;
import io.github.newbieking.accounting.core.exception.AccountingException;
import io.github.newbieking.accounting.core.spi.AuditRecorder;
import io.github.newbieking.accounting.core.spi.AuditRecorder.AuditEntry;
import io.github.newbieking.accounting.gl.api.PeriodCloseService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;

public class JdbcPeriodCloseService implements PeriodCloseService {

    private static final DateTimeFormatter YM_FMT = DateTimeFormatter.ofPattern("yyyy-MM");

    private final JdbcTemplate jdbc;
    private final AuditRecorder auditRecorder;
    private final boolean enforceOutboxGate;

    public JdbcPeriodCloseService(JdbcTemplate jdbc) {
        this(jdbc, null, false);
    }

    public JdbcPeriodCloseService(JdbcTemplate jdbc, AuditRecorder auditRecorder, boolean enforceOutboxGate) {
        this.jdbc = jdbc;
        this.auditRecorder = auditRecorder;
        this.enforceOutboxGate = enforceOutboxGate;
    }

    @Override
    @Transactional
    public void closePeriod(String tenantId, String periodYm, String operator) {
        if (enforceOutboxGate) {
            Long pendingCount = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM acc_outbox_event WHERE tenant_id = ? AND status IN ('PENDING', 'FAILED')",
                    Long.class, tenantId
            );
            if (pendingCount != null && pendingCount > 0) {
                throw new AccountingException(AccountingErrorCode.INVALID_STATE,
                        "Cannot close period " + periodYm + ": " + pendingCount + " unposted/failed outbox events remain");
            }
        }
        jdbc.update(
                """
                INSERT INTO acc_period_close (tenant_id, period_ym, status, closed_by, closed_at, updated_at)
                VALUES (?, ?, 'CLOSED', ?, now(), now())
                ON CONFLICT (tenant_id, period_ym)
                DO UPDATE SET status = 'CLOSED', closed_by = EXCLUDED.closed_by, closed_at = now(), updated_at = now()
                """,
                tenantId, periodYm, operator
        );
        if (auditRecorder != null) {
            auditRecorder.record(new AuditEntry(
                    tenantId, "PERIOD_CLOSE", periodYm, "CLOSE_PERIOD",
                    "OPEN", "CLOSED", operator, null, Map.of("periodYm", periodYm)
            ));
        }
    }

    @Override
    @Transactional
    public void reopenPeriod(String tenantId, String periodYm, String operator) {
        jdbc.update(
                """
                UPDATE acc_period_close
                   SET status = 'OPEN', closed_by = ?, updated_at = now()
                 WHERE tenant_id = ? AND period_ym = ?
                """,
                operator, tenantId, periodYm
        );
        if (auditRecorder != null) {
            auditRecorder.record(new AuditEntry(
                    tenantId, "PERIOD_CLOSE", periodYm, "REOPEN_PERIOD",
                    "CLOSED", "OPEN", operator, null, Map.of("periodYm", periodYm)
            ));
        }
    }

    @Override
    public boolean isPeriodClosed(String tenantId, LocalDate bizDate) {
        String ym = bizDate.format(YM_FMT);
        List<String> statuses = jdbc.queryForList(
                "SELECT status FROM acc_period_close WHERE tenant_id = ? AND period_ym = ?",
                String.class, tenantId, ym
        );
        return !statuses.isEmpty() && "CLOSED".equals(statuses.get(0));
    }
}
