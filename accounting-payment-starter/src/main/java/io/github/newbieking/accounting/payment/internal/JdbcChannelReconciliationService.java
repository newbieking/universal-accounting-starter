package io.github.newbieking.accounting.payment.internal;

import io.github.newbieking.accounting.core.exception.AccountingErrorCode;
import io.github.newbieking.accounting.core.exception.AccountingException;
import io.github.newbieking.accounting.core.spi.AuditRecorder;
import io.github.newbieking.accounting.core.spi.AuditRecorder.AuditEntry;
import io.github.newbieking.accounting.payment.api.ChannelReconciliationService;
import io.github.newbieking.accounting.payment.internal.ChannelReconciliationMatcher.LocalReceiptItem;
import io.github.newbieking.accounting.payment.internal.ChannelReconciliationMatcher.MatchSummary;
import io.github.newbieking.accounting.payment.internal.ChannelReconciliationMatcher.MatchedDiff;
import io.github.newbieking.accounting.payment.spi.ChannelStatementSpi;
import io.github.newbieking.accounting.payment.spi.ChannelStatementSpi.ChannelStatementItem;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

public class JdbcChannelReconciliationService implements ChannelReconciliationService {

    private final JdbcTemplate jdbc;
    private final AuditRecorder auditRecorder;
    private final Map<String, ChannelStatementSpi> statementSpis;

    public JdbcChannelReconciliationService(
            JdbcTemplate jdbc,
            AuditRecorder auditRecorder,
            List<ChannelStatementSpi> spis
    ) {
        this.jdbc = jdbc;
        this.auditRecorder = auditRecorder;
        this.statementSpis = spis.stream()
                .collect(Collectors.toMap(s -> s.channelCode().trim().toUpperCase(), s -> s));
    }

    @Override
    @Transactional
    public ReconciliationBatchView reconcile(ReconcileChannelCmd cmd) {
        String channel = cmd.channel().trim().toUpperCase();
        String currency = (cmd.currency() == null || cmd.currency().isBlank()) ? "CNY" : cmd.currency().trim().toUpperCase();
        ChannelStatementSpi spi = statementSpis.get(channel);
        if (spi == null) {
            throw new AccountingException(AccountingErrorCode.CHANNEL_NOT_REGISTERED,
                    "No ChannelStatementSpi registered for channel: " + channel);
        }

        List<LocalReceiptItem> localItems = jdbc.query(
                """
                SELECT id, channel_txn_id, txn_type, amount_minor, status
                  FROM acc_payment_receipt
                 WHERE tenant_id = ? AND channel = ? AND biz_date = ? AND currency = ?
                 ORDER BY id
                """,
                (rs, rowNum) -> new LocalReceiptItem(
                        rs.getLong("id"),
                        rs.getString("channel_txn_id"),
                        rs.getString("txn_type"),
                        rs.getLong("amount_minor"),
                        rs.getString("status")
                ),
                cmd.tenantId(), channel, cmd.bizDate(), currency
        );

        List<ChannelStatementItem> channelItems = spi.fetchStatement(cmd.tenantId(), cmd.bizDate());
        MatchSummary summary = ChannelReconciliationMatcher.match(localItems, channelItems);
        String status = summary.diffs().isEmpty() ? "BALANCED" : "DISCREPANCY";

        // Idempotent re-run for same (tenant, channel, biz_date): replace previous batch diffs
        List<Long> existing = jdbc.queryForList(
                "SELECT id FROM acc_reconciliation_batch WHERE tenant_id = ? AND channel = ? AND biz_date = ? FOR UPDATE",
                Long.class, cmd.tenantId(), channel, cmd.bizDate()
        );
        long batchId;
        if (!existing.isEmpty()) {
            batchId = existing.get(0);
            jdbc.update("DELETE FROM acc_reconciliation_diff WHERE batch_id = ?", batchId);
            jdbc.update(
                    """
                    UPDATE acc_reconciliation_batch
                       SET currency = ?, status = ?, local_count = ?, channel_count = ?,
                           local_net_minor = ?, channel_net_minor = ?, diff_count = ?, finished_at = now()
                     WHERE id = ?
                    """,
                    currency, status, summary.localCount(), summary.channelCount(),
                    summary.localNetMinor(), summary.channelNetMinor(), summary.diffs().size(), batchId
            );
        } else {
            batchId = jdbc.queryForObject(
                    """
                    INSERT INTO acc_reconciliation_batch (
                        tenant_id, channel, biz_date, currency, status,
                        local_count, channel_count, local_net_minor, channel_net_minor, diff_count
                    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    RETURNING id
                    """,
                    Long.class,
                    cmd.tenantId(), channel, cmd.bizDate(), currency, status,
                    summary.localCount(), summary.channelCount(),
                    summary.localNetMinor(), summary.channelNetMinor(), summary.diffs().size()
            );
        }

        for (MatchedDiff diff : summary.diffs()) {
            jdbc.update(
                    """
                    INSERT INTO acc_reconciliation_diff (
                        batch_id, tenant_id, channel, channel_txn_id, receipt_id,
                        diff_type, local_amount_minor, channel_amount_minor
                    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                    """,
                    batchId, cmd.tenantId(), channel, diff.channelTxnId(), diff.receiptId(),
                    diff.diffType(), diff.localAmountMinor(), diff.channelAmountMinor()
            );
        }

        auditRecorder.record(new AuditEntry(
                cmd.tenantId(), "RECONCILIATION_BATCH", String.valueOf(batchId), "RECONCILE",
                null, status, cmd.actorId(), null,
                Map.of("channel", channel, "bizDate", cmd.bizDate().toString(),
                        "localNetMinor", summary.localNetMinor(), "channelNetMinor", summary.channelNetMinor(),
                        "diffCount", summary.diffs().size())
        ));

        return new ReconciliationBatchView(
                batchId, channel, cmd.bizDate(), currency, status,
                summary.localCount(), summary.channelCount(),
                summary.localNetMinor(), summary.channelNetMinor(), summary.diffs().size()
        );
    }

    @Override
    @Transactional
    public void resolveDiff(ResolveDiffCmd cmd) {
        String targetStatus = cmd.resolutionStatus().trim().toUpperCase();
        if (!"RESOLVED".equals(targetStatus) && !"IGNORED".equals(targetStatus)) {
            throw new AccountingException(AccountingErrorCode.INVALID_ARGUMENT,
                    "resolutionStatus must be RESOLVED or IGNORED, got: " + targetStatus);
        }
        int updated = jdbc.update(
                """
                UPDATE acc_reconciliation_diff
                   SET resolution_status = ?, resolution_note = ?, resolved_by = ?, resolved_at = now()
                 WHERE id = ? AND tenant_id = ? AND resolution_status = 'OPEN'
                """,
                targetStatus, cmd.resolutionNote(), cmd.actorId(), cmd.diffId(), cmd.tenantId()
        );
        if (updated == 0) {
            throw new AccountingException(AccountingErrorCode.NOT_FOUND,
                    "Open reconciliation diff not found: " + cmd.diffId());
        }
        auditRecorder.record(new AuditEntry(
                cmd.tenantId(), "RECONCILIATION_DIFF", String.valueOf(cmd.diffId()), "RESOLVE_DIFF",
                "OPEN", targetStatus, cmd.actorId(), null,
                Map.of("note", cmd.resolutionNote() == null ? "" : cmd.resolutionNote())
        ));
    }

    @Override
    public List<ReconciliationDiffView> listDiffs(String tenantId, long batchId) {
        return jdbc.query(
                """
                SELECT id, batch_id, channel, channel_txn_id, receipt_id,
                       diff_type, local_amount_minor, channel_amount_minor,
                       resolution_status, resolution_note
                  FROM acc_reconciliation_diff
                 WHERE tenant_id = ? AND batch_id = ?
                 ORDER BY id
                """,
                (rs, rowNum) -> new ReconciliationDiffView(
                        rs.getLong("id"),
                        rs.getLong("batch_id"),
                        rs.getString("channel"),
                        rs.getString("channel_txn_id"),
                        (Long) rs.getObject("receipt_id"),
                        rs.getString("diff_type"),
                        (Long) rs.getObject("local_amount_minor"),
                        (Long) rs.getObject("channel_amount_minor"),
                        rs.getString("resolution_status"),
                        rs.getString("resolution_note")
                ),
                tenantId, batchId
        );
    }
}
