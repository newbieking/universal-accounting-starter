package io.github.newbieking.accounting.writeoff.autoconfigure;

import io.github.newbieking.accounting.core.autoconfigure.AccountingProperties;
import io.github.newbieking.accounting.core.spi.AccountingEventPublisher;
import io.github.newbieking.accounting.core.spi.AuditRecorder;
import io.github.newbieking.accounting.core.spi.DocumentNoGenerator;
import io.github.newbieking.accounting.core.spi.IdempotencyExecutor;
import io.github.newbieking.accounting.payment.api.PaymentReceiptService;
import io.github.newbieking.accounting.payment.autoconfigure.PaymentAutoConfiguration;
import io.github.newbieking.accounting.writeoff.api.AccountingReconciliationService;
import io.github.newbieking.accounting.writeoff.api.BillingWriteoffService;
import io.github.newbieking.accounting.writeoff.api.SourceAccountService;
import io.github.newbieking.accounting.writeoff.internal.DefaultAccountTypePolicy;
import io.github.newbieking.accounting.writeoff.internal.DefaultRefundPriorityStrategy;
import io.github.newbieking.accounting.writeoff.internal.JdbcAccountingReconciliationService;
import io.github.newbieking.accounting.writeoff.internal.JdbcBillingWriteoffService;
import io.github.newbieking.accounting.writeoff.internal.JdbcSourceAccountService;
import io.github.newbieking.accounting.writeoff.internal.ProportionalDiscountAllocator;
import io.github.newbieking.accounting.writeoff.spi.AccountTypePolicy;
import io.github.newbieking.accounting.writeoff.spi.DiscountAllocator;
import io.github.newbieking.accounting.writeoff.spi.RefundPriorityStrategy;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.JdbcTemplate;

@AutoConfiguration(
        after = PaymentAutoConfiguration.class,
        afterName = {
                "org.springframework.boot.autoconfigure.jdbc.JdbcTemplateAutoConfiguration",
                "org.springframework.boot.autoconfigure.jackson.JacksonAutoConfiguration"
        }
)
@ConditionalOnProperty(prefix = "accounting.writeoff", name = "enabled", havingValue = "true", matchIfMissing = true)
public class WriteoffAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    public AccountTypePolicy accountTypePolicy() {
        return new DefaultAccountTypePolicy();
    }

    @Bean
    @ConditionalOnMissingBean
    public RefundPriorityStrategy refundPriorityStrategy() {
        return new DefaultRefundPriorityStrategy();
    }

    @Bean
    @ConditionalOnMissingBean
    public DiscountAllocator discountAllocator() {
        return new ProportionalDiscountAllocator();
    }

    @Bean
    @ConditionalOnBean({JdbcTemplate.class, IdempotencyExecutor.class, AccountingEventPublisher.class})
    @ConditionalOnMissingBean
    public SourceAccountService sourceAccountService(
            JdbcTemplate jdbcTemplate,
            IdempotencyExecutor idempotencyExecutor,
            AccountingEventPublisher eventPublisher,
            AccountTypePolicy accountTypePolicy
    ) {
        return new JdbcSourceAccountService(jdbcTemplate, idempotencyExecutor, eventPublisher, accountTypePolicy);
    }

    @Bean
    @ConditionalOnBean({JdbcTemplate.class, ObjectMapper.class, PaymentReceiptService.class, SourceAccountService.class})
    @ConditionalOnMissingBean
    public BillingWriteoffService billingWriteoffService(
            JdbcTemplate jdbcTemplate,
            ObjectMapper objectMapper,
            IdempotencyExecutor idempotencyExecutor,
            DocumentNoGenerator documentNoGenerator,
            AccountingEventPublisher eventPublisher,
            PaymentReceiptService paymentReceiptService,
            SourceAccountService sourceAccountService,
            DiscountAllocator discountAllocator,
            RefundPriorityStrategy refundPriorityStrategy,
            AccountingProperties properties,
            ObjectProvider<AuditRecorder> auditRecorderProvider
    ) {
        return new JdbcBillingWriteoffService(
                jdbcTemplate, objectMapper, idempotencyExecutor, documentNoGenerator, eventPublisher,
                paymentReceiptService, sourceAccountService, discountAllocator, refundPriorityStrategy,
                properties.resolveClearedBillRedPolicy(), auditRecorderProvider.getIfAvailable()
        );
    }

    @Bean
    @ConditionalOnBean(JdbcTemplate.class)
    @ConditionalOnMissingBean
    public AccountingReconciliationService accountingReconciliationService(JdbcTemplate jdbcTemplate) {
        return new JdbcAccountingReconciliationService(jdbcTemplate);
    }
}
