package io.github.newbieking.accounting.sample.full;

import io.github.newbieking.accounting.payment.spi.PaymentChannelAdapter;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;

import java.util.UUID;

@SpringBootApplication
public class FullAccountingApplication {

    public static void main(String[] args) {
        SpringApplication.run(FullAccountingApplication.class, args);
    }

    @Bean
    public PaymentChannelAdapter wechatChannelAdapter() {
        return new PaymentChannelAdapter() {
            @Override
            public String channelCode() {
                return "WECHAT";
            }

            @Override
            public ChannelTxnResult pay(ChannelPayCommand cmd) {
                return new ChannelTxnResult(true, "wx_pay_" + UUID.randomUUID().toString().substring(0, 8), "SUCCESS", null);
            }

            @Override
            public ChannelTxnResult refund(ChannelRefundCommand cmd) {
                return new ChannelTxnResult(true, "wx_ref_" + UUID.randomUUID().toString().substring(0, 8), "SUCCESS", null);
            }
        };
    }
}
