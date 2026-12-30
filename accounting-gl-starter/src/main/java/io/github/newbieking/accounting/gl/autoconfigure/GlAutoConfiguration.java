package io.github.newbieking.accounting.gl.autoconfigure;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.newbieking.accounting.core.autoconfigure.AccountingCoreAutoConfiguration;
import io.github.newbieking.accounting.core.spi.DocumentNoGenerator;
import io.github.newbieking.accounting.core.spi.IdempotencyExecutor;
import io.github.newbieking.accounting.gl.api.GlPostingService;
import io.github.newbieking.accounting.gl.api.PeriodCloseService;
import io.github.newbieking.accounting.gl.internal.DefaultAccountingRuleEngine;
import io.github.newbieking.accounting.gl.internal.JdbcGlPostingService;
import io.github.newbieking.accounting.gl.internal.JdbcPeriodCloseService;
import io.github.newbieking.accounting.gl.spi.AccountingRuleEngine;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.JdbcTemplate;

@AutoConfiguration(
        after = AccountingCoreAutoConfiguration.class,
        afterName = {
                "org.springframework.boot.autoconfigure.jdbc.JdbcTemplateAutoConfiguration",
                "org.springframework.boot.autoconfigure.jackson.JacksonAutoConfiguration"
        }
)
@ConditionalOnProperty(prefix = "accounting.gl", name = "enabled", havingValue = "true", matchIfMissing = true)
public class GlAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    public AccountingRuleEngine accountingRuleEngine() {
        return new DefaultAccountingRuleEngine();
    }

    @Bean
    @ConditionalOnBean(JdbcTemplate.class)
    @ConditionalOnMissingBean
    public PeriodCloseService periodCloseService(JdbcTemplate jdbcTemplate) {
        return new JdbcPeriodCloseService(jdbcTemplate);
    }

    @Bean
    @ConditionalOnBean({JdbcTemplate.class, ObjectMapper.class, IdempotencyExecutor.class, DocumentNoGenerator.class})
    @ConditionalOnMissingBean
    public GlPostingService glPostingService(
            JdbcTemplate jdbcTemplate,
            ObjectMapper objectMapper,
            IdempotencyExecutor idempotencyExecutor,
            DocumentNoGenerator documentNoGenerator,
            PeriodCloseService periodCloseService,
            AccountingRuleEngine accountingRuleEngine
    ) {
        return new JdbcGlPostingService(
                jdbcTemplate, objectMapper, idempotencyExecutor, documentNoGenerator,
                periodCloseService, accountingRuleEngine
        );
    }
}
