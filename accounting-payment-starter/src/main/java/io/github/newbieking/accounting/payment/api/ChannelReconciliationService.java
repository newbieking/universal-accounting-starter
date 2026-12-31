package io.github.newbieking.accounting.payment.api;

import java.time.LocalDate;
import java.util.List;

/**
 * External payment channel reconciliation API (T+1 statement matching & discrepancy resolution).
 */
public interface ChannelReconciliationService {

    ReconciliationBatchView reconcile(ReconcileChannelCmd cmd);

    void resolveDiff(ResolveDiffCmd cmd);

    List<ReconciliationDiffView> listDiffs(String tenantId, long batchId);

    record ReconcileChannelCmd(
            String tenantId,
            String channel,
            LocalDate bizDate,
            String currency,
            String actorId
    ) {}

    record ResolveDiffCmd(
            String tenantId,
            long diffId,
            String resolutionStatus,  // RESOLVED / IGNORED
            String resolutionNote,
            String actorId
    ) {}

    record ReconciliationBatchView(
            long batchId,
            String channel,
            LocalDate bizDate,
            String currency,
            String status,
            int localCount,
            int channelCount,
            long localNetMinor,
            long channelNetMinor,
            int diffCount
    ) {}

    record ReconciliationDiffView(
            long diffId,
            long batchId,
            String channel,
            String channelTxnId,
            Long receiptId,
            String diffType,
            Long localAmountMinor,
            Long channelAmountMinor,
            String resolutionStatus,
            String resolutionNote
    ) {}
}
