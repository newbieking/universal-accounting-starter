package io.github.newbieking.accounting.gl.api;

import java.time.LocalDate;

/**
 * Fiscal period close governance API (prevents backdated postings into closed periods).
 */
public interface PeriodCloseService {

    void closePeriod(String tenantId, String periodYm, String operator);

    void reopenPeriod(String tenantId, String periodYm, String operator);

    boolean isPeriodClosed(String tenantId, LocalDate bizDate);
}
