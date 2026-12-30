package io.github.newbieking.accounting.sample.minimal;

import io.github.newbieking.accounting.core.autoconfigure.AccountingMigrationLocations;
import io.github.newbieking.accounting.core.model.BizContext;
import io.github.newbieking.accounting.core.model.Money;
import io.github.newbieking.accounting.payment.api.PaymentReceiptService;
import io.github.newbieking.accounting.payment.api.PaymentReceiptService.PaymentReceiptView;
import io.github.newbieking.accounting.payment.api.PaymentReceiptService.RecordPayCmd;
import io.github.newbieking.accounting.payment.api.PaymentReceiptService.RefundPaymentCmd;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

@Testcontainers
@SpringBootTest(classes = MinimalEcommerceApplication.class)
class MinimalEcommerceSampleTest {

    @Container
    static final PostgreSQLContainer<?> PG = new PostgreSQLContainer<>("postgres:16-alpine");

    @DynamicPropertySource
    static void registerProps(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", PG::getJdbcUrl);
        registry.add("spring.datasource.username", PG::getUsername);
        registry.add("spring.datasource.password", PG::getPassword);
    }

    @Autowired JdbcTemplate jdbc;
    @Autowired PaymentReceiptService paymentService;

    private static boolean migrated = false;

    @BeforeEach
    void initSchemaOnce() throws Exception {
        if (migrated) return;
        List<String> locations = AccountingMigrationLocations.discoverPresentLocations();
        // Only Pack 0 and Pack 1 should be discovered on classpath
        assertEquals(List.of(AccountingMigrationLocations.CORE, AccountingMigrationLocations.PAYMENT), locations);

        PathMatchingResourcePatternResolver resolver = new PathMatchingResourcePatternResolver();
        for (String loc : locations) {
            for (Resource r : resolver.getResources(loc + "/*.sql")) {
                jdbc.execute(r.getContentAsString(StandardCharsets.UTF_8));
            }
        }
        migrated = true;
    }

    @Test
    void payIdempotentReplayAndPartialRefund() {
        BizContext ctx = new BizContext("mall-cn", "USER-1001", "ECOMMERCE_ORDER", "ORD-20261230-01");
        RecordPayCmd payCmd = new RecordPayCmd(
                ctx, "WECHAT", Money.cny(9900), null, true, "Direct WeChat checkout", "pay-idem-01", Map.of()
        );

        PaymentReceiptView first = paymentService.recordPay(payCmd);
        PaymentReceiptView replay = paymentService.recordPay(payCmd);

        assertEquals("SUCCESS", first.status());
        assertEquals(first.id(), replay.id());
        assertEquals(first.receiptNo(), replay.receiptNo());

        PaymentReceiptView refund = paymentService.refund(new RefundPaymentCmd(
                "mall-cn", first.id(), Money.cny(3000), "Partial item return", "ref-idem-01"
        ));
        assertEquals("REFUND", refund.txnType());
        assertEquals(3000L, refund.amountMinor());

        Long origRefunded = jdbc.queryForObject(
                "SELECT refunded_minor FROM acc_payment_receipt WHERE id = ?", Long.class, first.id()
        );
        assertEquals(3000L, origRefunded);
    }
}
