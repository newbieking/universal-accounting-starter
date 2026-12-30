package io.github.newbieking.accounting.gl.internal;

import io.github.newbieking.accounting.gl.api.PeriodCloseService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;

public class JdbcPeriodCloseService implements PeriodCloseService {

    private static final DateTimeFormatter YM_FMT = DateTimeFormatter.ofPattern("yyyy-MM");

    private final JdbcTemplate jdbc;

    public JdbcPeriodCloseService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    @Transactional
    public void closePeriod(String tenantId, String periodYm, String operator) {
        jdbc.update(
                """
                INSERT INTO acc_period_close (tenant_id, period_ym, status, closed_by, closed_at, updated_at)
                VALUES (?, ?, 'CLOSED', ?, now(), now())
                ON CONFLICT (tenant_id, period_ym)
                DO UPDATE SET status = 'CLOSED', closed_by = EXCLUDED.closed_by, closed_at = now(), updated_at = now()
                """,
                tenantId, periodYm, operator
        );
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
