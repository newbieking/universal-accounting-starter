package io.github.newbieking.accounting.payment.autoconfigure;

import io.github.newbieking.accounting.core.autoconfigure.AccountingCoreAutoConfiguration;
import io.github.newbieking.accounting.core.spi.AccountingEventPublisher;
import io.github.newbieking.accounting.core.spi.AuditRecorder;
import io.github.newbieking.accounting.core.spi.DocumentNoGenerator;
import io.github.newbieking.accounting.core.spi.IdempotencyExecutor;
import io.github.newbieking.accounting.payment.api.ChannelReconciliationService;
import io.github.newbieking.accounting.payment.api.PaymentReceiptService;
import io.github.newbieking.accounting.payment.internal.JdbcChannelReconciliationService;
import io.github.newbieking.accounting.payment.internal.JdbcPaymentReceiptService;
import io.github.newbieking.accounting.payment.spi.ChannelStatementSpi;
import io.github.newbieking.accounting.payment.spi.PaymentChannelAdapter;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;

@AutoConfiguration(
        after = AccountingCoreAutoConfiguration.class,
        afterName = "org.springframework.boot.autoconfigure.jdbc.JdbcTemplateAutoConfiguration"
)
@ConditionalOnProperty(prefix = "accounting.payment", name = "enabled", havingValue = "true", matchIfMissing = true)
public class PaymentAutoConfiguration {

    @Bean
    @ConditionalOnBean({JdbcTemplate.class, IdempotencyExecutor.class, DocumentNoGenerator.class, AccountingEventPublisher.class})
    @ConditionalOnMissingBean
    public PaymentReceiptService paymentReceiptService(
            JdbcTemplate jdbcTemplate,
            IdempotencyExecutor idempotencyExecutor,
            DocumentNoGenerator documentNoGenerator,
            AccountingEventPublisher eventPublisher,
            ObjectProvider<List<PaymentChannelAdapter>> adaptersProvider
    ) {
        List<PaymentChannelAdapter> adapters = adaptersProvider.getIfAvailable(List::of);
        return new JdbcPaymentReceiptService(jdbcTemplate, idempotencyExecutor, documentNoGenerator, eventPublisher, adapters);
    }

    @Bean
    @ConditionalOnBean({JdbcTemplate.class, AuditRecorder.class})
    @ConditionalOnMissingBean
    public ChannelReconciliationService channelReconciliationService(
            JdbcTemplate jdbcTemplate,
            AuditRecorder auditRecorder,
            ObjectProvider<List<ChannelStatementSpi>> statementSpisProvider
    ) {
        List<ChannelStatementSpi> spis = statementSpisProvider.getIfAvailable(List::of);
        return new JdbcChannelReconciliationService(jdbcTemplate, auditRecorder, spis);
    }
}
