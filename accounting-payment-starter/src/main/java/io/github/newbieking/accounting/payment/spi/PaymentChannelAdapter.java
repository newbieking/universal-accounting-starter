package io.github.newbieking.accounting.payment.spi;

import io.github.newbieking.accounting.core.model.BizContext;
import io.github.newbieking.accounting.core.model.Money;

import java.util.Map;

/**
 * External payment channel adapter SPI (e.g. WECHAT, ALIPAY, STRIPE, BANK).
 * Host applications register one bean per channel; the starter routes by channelCode().
 */
public interface PaymentChannelAdapter {

    String channelCode();

    ChannelTxnResult pay(ChannelPayCommand cmd);

    ChannelTxnResult refund(ChannelRefundCommand cmd);

    record ChannelPayCommand(
            BizContext ctx,
            String receiptNo,
            Money amount,
            String memo,
            Map<String, Object> channelParams
    ) {}

    record ChannelRefundCommand(
            BizContext ctx,
            String refundReceiptNo,
            String originChannelTxnId,
            Money refundAmount,
            String reason
    ) {}

    record ChannelTxnResult(
            boolean success,
            String channelTxnId,
            String rawStatus,
            String failureReason
    ) {}
}
