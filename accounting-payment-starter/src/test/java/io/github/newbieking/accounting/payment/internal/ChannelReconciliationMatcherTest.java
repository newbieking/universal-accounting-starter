package io.github.newbieking.accounting.payment.internal;

import io.github.newbieking.accounting.payment.internal.ChannelReconciliationMatcher.LocalReceiptItem;
import io.github.newbieking.accounting.payment.internal.ChannelReconciliationMatcher.MatchSummary;
import io.github.newbieking.accounting.payment.spi.ChannelStatementSpi.ChannelStatementItem;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ChannelReconciliationMatcherTest {

    @Test
    void balancedWhenAllTransactionsMatch() {
        List<LocalReceiptItem> local = List.of(
                new LocalReceiptItem(1L, "WX-1", "PAY", 10000L, "SUCCESS"),
                new LocalReceiptItem(2L, "WX-2", "REFUND", 3000L, "SUCCESS")
        );
        List<ChannelStatementItem> ext = List.of(
                new ChannelStatementItem("WX-1", "PAY", 10000L, "CNY", "SUCCESS"),
                new ChannelStatementItem("WX-2", "REFUND", 3000L, "CNY", "SUCCESS")
        );
        MatchSummary summary = ChannelReconciliationMatcher.match(local, ext);
        assertTrue(summary.diffs().isEmpty());
        assertEquals(7000L, summary.localNetMinor());
        assertEquals(7000L, summary.channelNetMinor());
    }

    @Test
    void detectsAllFourDiscrepancyTypes() {
        List<LocalReceiptItem> local = List.of(
                new LocalReceiptItem(1L, "WX-AMT", "PAY", 10000L, "SUCCESS"),
                new LocalReceiptItem(2L, "WX-STS", "PAY", 5000L, "FAILED"),
                new LocalReceiptItem(3L, "WX-ONLY-LOCAL", "PAY", 2000L, "SUCCESS")
        );
        List<ChannelStatementItem> ext = List.of(
                new ChannelStatementItem("WX-AMT", "PAY", 9900L, "CNY", "SUCCESS"),
                new ChannelStatementItem("WX-STS", "PAY", 5000L, "CNY", "SUCCESS"),
                new ChannelStatementItem("WX-ONLY-EXT", "PAY", 4000L, "CNY", "SUCCESS")
        );
        MatchSummary summary = ChannelReconciliationMatcher.match(local, ext);
        assertEquals(4, summary.diffs().size());
        assertEquals("AMOUNT_MISMATCH", summary.diffs().get(0).diffType());
        assertEquals("STATUS_MISMATCH", summary.diffs().get(1).diffType());
        assertEquals("MISSING_LOCAL", summary.diffs().get(2).diffType());
        assertEquals("MISSING_CHANNEL", summary.diffs().get(3).diffType());
    }
}
