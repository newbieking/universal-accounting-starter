package io.github.newbieking.accounting.payment.spi;

import java.time.LocalDate;
import java.util.List;

/**
 * SPI for loading external payment channel settlement statements for daily reconciliation.
 */
public interface ChannelStatementSpi {

    String channelCode();

    List<ChannelStatementItem> fetchStatement(String tenantId, LocalDate bizDate);

    record ChannelStatementItem(
            String channelTxnId,
            String txnType,      // PAY / REFUND
            long amountMinor,
            String currency,
            String status        // SUCCESS / FAILED
    ) {}
}
