package io.github.newbieking.accounting.payment.internal;

import io.github.newbieking.accounting.payment.spi.ChannelStatementSpi.ChannelStatementItem;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Pure matching engine comparing local payment receipts against external channel statement items.
 */
public final class ChannelReconciliationMatcher {

    private ChannelReconciliationMatcher() {}

    public record LocalReceiptItem(
            long receiptId,
            String channelTxnId,
            String txnType,
            long amountMinor,
            String status
    ) {}

    public record MatchedDiff(
            String channelTxnId,
            Long receiptId,
            String diffType,
            Long localAmountMinor,
            Long channelAmountMinor
    ) {}

    public record MatchSummary(
            int localCount,
            int channelCount,
            long localNetMinor,
            long channelNetMinor,
            List<MatchedDiff> diffs
    ) {}

    public static MatchSummary match(List<LocalReceiptItem> localItems, List<ChannelStatementItem> channelItems) {
        Map<String, LocalReceiptItem> localByTxn = new LinkedHashMap<>();
        List<MatchedDiff> diffs = new ArrayList<>();
        long localNet = 0L;

        for (LocalReceiptItem item : localItems) {
            if ("SUCCESS".equals(item.status())) {
                localNet += "PAY".equals(item.txnType()) ? item.amountMinor() : -item.amountMinor();
            }
            if (item.channelTxnId() == null || item.channelTxnId().isBlank()) {
                diffs.add(new MatchedDiff(null, item.receiptId(), "MISSING_CHANNEL", item.amountMinor(), null));
            } else {
                localByTxn.put(item.channelTxnId(), item);
            }
        }

        long channelNet = 0L;
        for (ChannelStatementItem ext : channelItems) {
            if ("SUCCESS".equals(ext.status())) {
                channelNet += "PAY".equals(ext.txnType()) ? ext.amountMinor() : -ext.amountMinor();
            }
            LocalReceiptItem local = localByTxn.remove(ext.channelTxnId());
            if (local == null) {
                diffs.add(new MatchedDiff(ext.channelTxnId(), null, "MISSING_LOCAL", null, ext.amountMinor()));
            } else if (!local.status().equals(ext.status()) || !local.txnType().equals(ext.txnType())) {
                diffs.add(new MatchedDiff(ext.channelTxnId(), local.receiptId(), "STATUS_MISMATCH", local.amountMinor(), ext.amountMinor()));
            } else if (local.amountMinor() != ext.amountMinor()) {
                diffs.add(new MatchedDiff(ext.channelTxnId(), local.receiptId(), "AMOUNT_MISMATCH", local.amountMinor(), ext.amountMinor()));
            }
        }

        for (LocalReceiptItem unmatched : localByTxn.values()) {
            diffs.add(new MatchedDiff(unmatched.channelTxnId(), unmatched.receiptId(), "MISSING_CHANNEL", unmatched.amountMinor(), null));
        }

        return new MatchSummary(localItems.size(), channelItems.size(), localNet, channelNet, diffs);
    }
}
