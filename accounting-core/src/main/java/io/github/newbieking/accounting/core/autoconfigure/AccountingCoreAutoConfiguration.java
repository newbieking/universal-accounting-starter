package io.github.newbieking.accounting.core.autoconfigure;

import io.github.newbieking.accounting.core.internal.DefaultCurrencyRegistry;
import io.github.newbieking.accounting.core.internal.DefaultDocumentNoGenerator;
import io.github.newbieking.accounting.core.internal.JdbcAuditRecorder;
import io.github.newbieking.accounting.core.internal.JdbcIdempotencyExecutor;
import io.github.newbieking.accounting.core.internal.JdbcOutboxEventPublisher;
import io.github.newbieking.accounting.core.spi.AccountingEventPublisher;
import io.github.newbieking.accounting.core.spi.AuditRecorder;
import io.github.newbieking.accounting.core.spi.CurrencyRegistry;
import io.github.newbieking.accounting.core.spi.DocumentNoGenerator;
import io.github.newbieking.accounting.core.spi.IdempotencyExecutor;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.JdbcTemplate;

@AutoConfiguration(afterName = {
        "org.springframework.boot.autoconfigure.jdbc.JdbcTemplateAutoConfiguration",
        "org.springframework.boot.autoconfigure.jackson.JacksonAutoConfiguration"
})
@EnableConfigurationProperties(AccountingProperties.class)
public class AccountingCoreAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    public DocumentNoGenerator documentNoGenerator() {
        return new DefaultDocumentNoGenerator();
    }

    @Bean
    @ConditionalOnBean({JdbcTemplate.class, ObjectMapper.class})
    @ConditionalOnMissingBean
    public IdempotencyExecutor idempotencyExecutor(JdbcTemplate jdbcTemplate, ObjectMapper objectMapper) {
        return new JdbcIdempotencyExecutor(jdbcTemplate, objectMapper);
    }

    @Bean
    @ConditionalOnMissingBean
    public CurrencyRegistry currencyRegistry() {
        return new DefaultCurrencyRegistry();
    }

    @Bean
    @ConditionalOnBean({JdbcTemplate.class, ObjectMapper.class})
    @ConditionalOnMissingBean
    public AuditRecorder auditRecorder(JdbcTemplate jdbcTemplate, ObjectMapper objectMapper) {
        return new JdbcAuditRecorder(jdbcTemplate, objectMapper);
    }

    @Bean
    @ConditionalOnBean({JdbcTemplate.class, ObjectMapper.class})
    @ConditionalOnMissingBean
    public AccountingEventPublisher accountingEventPublisher(JdbcTemplate jdbcTemplate, ObjectMapper objectMapper) {
        return new JdbcOutboxEventPublisher(jdbcTemplate, objectMapper);
    }
}
