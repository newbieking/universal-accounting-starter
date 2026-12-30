package io.github.newbieking.accounting.writeoff.api;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * Projection drift self-check (full & incremental) and T+1 finance summary query API.
 */
public interface AccountingReconciliationService {

    DriftHealthReport checkProjectionDrift(String tenantId);

    /** Incremental window drift check backed by (tenant_id, updated_at) indexes for large datasets. */
    DriftHealthReport checkIncrementalDrift(String tenantId, OffsetDateTime updatedSince);

    List<T1FinanceSummaryRow> queryT1Summary(String tenantId, String bizDate);

    record DriftHealthReport(
            String tenantId,
            long billDriftCount,
            long accountDriftCount
    ) {
        public boolean isHealthy() {
            return billDriftCount == 0 && accountDriftCount == 0;
        }
    }

    record T1FinanceSummaryRow(
            String bizDate,
            String currency,
            String accountingItem,
            String dimension,
            long netMinor
    ) {}
}
