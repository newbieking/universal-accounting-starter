package io.github.newbieking.accounting.sample.full;

import io.github.newbieking.accounting.core.autoconfigure.AccountingMigrationLocations;
import io.github.newbieking.accounting.core.exception.AccountingErrorCode;
import io.github.newbieking.accounting.core.exception.AccountingException;
import io.github.newbieking.accounting.core.model.BizContext;
import io.github.newbieking.accounting.core.model.Money;
import io.github.newbieking.accounting.core.spi.AuditRecorder;
import io.github.newbieking.accounting.gl.api.GlPostingService;
import io.github.newbieking.accounting.gl.api.GlPostingService.PostVoucherCmd;
import io.github.newbieking.accounting.gl.api.GlReconciliationService;
import io.github.newbieking.accounting.gl.api.PeriodCloseService;
import io.github.newbieking.accounting.gl.spi.AccountingRuleEngine.GlEntrySpec;
import io.github.newbieking.accounting.writeoff.api.AccountingReconciliationService;
import io.github.newbieking.accounting.writeoff.api.AccountingReconciliationService.DriftHealthReport;
import io.github.newbieking.accounting.writeoff.api.BillingWriteoffService;
import io.github.newbieking.accounting.writeoff.api.BillingWriteoffService.ApplyWriteoffCmd;
import io.github.newbieking.accounting.writeoff.api.BillingWriteoffService.BillLineInput;
import io.github.newbieking.accounting.writeoff.api.BillingWriteoffService.BillView;
import io.github.newbieking.accounting.writeoff.api.BillingWriteoffService.IssueBlueBillCmd;
import io.github.newbieking.accounting.writeoff.api.BillingWriteoffService.RedRefundLineCmd;
import io.github.newbieking.accounting.writeoff.api.BillingWriteoffService.RedRefundView;
import io.github.newbieking.accounting.writeoff.api.BillingWriteoffService.WriteoffSourceInput;
import io.github.newbieking.accounting.writeoff.api.SourceAccountService;
import io.github.newbieking.accounting.writeoff.api.SourceAccountService.AccountBalanceView;
import io.github.newbieking.accounting.writeoff.api.SourceAccountService.AccountChangeCmd;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

@Testcontainers
@SpringBootTest(classes = FullAccountingApplication.class)
class FullAccountingFlowTest {

    @Container
    static final PostgreSQLContainer<?> PG = new PostgreSQLContainer<>("postgres:16-alpine");

    @DynamicPropertySource
    static void registerProps(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", PG::getJdbcUrl);
        registry.add("spring.datasource.username", PG::getUsername);
        registry.add("spring.datasource.password", PG::getPassword);
    }

    @Autowired JdbcTemplate jdbc;
    @Autowired SourceAccountService accountService;
    @Autowired BillingWriteoffService writeoffService;
    @Autowired AccountingReconciliationService reconciliationService;
    @Autowired GlPostingService glPostingService;
    @Autowired GlReconciliationService glReconciliationService;
    @Autowired PeriodCloseService periodCloseService;
    @Autowired AuditRecorder auditRecorder;

    private static boolean migrated = false;

    @BeforeEach
    void initSchemaOnce() throws Exception {
        if (migrated) return;
        List<String> locations = AccountingMigrationLocations.discoverPresentLocations();
        assertEquals(List.of(
                AccountingMigrationLocations.CORE,
                AccountingMigrationLocations.PAYMENT,
                AccountingMigrationLocations.WRITEOFF,
                AccountingMigrationLocations.GL
        ), locations);

        PathMatchingResourcePatternResolver resolver = new PathMatchingResourcePatternResolver();
        for (String loc : locations) {
            Resource[] resources = resolver.getResources(loc + "/*.sql");
            Arrays.sort(resources, Comparator.comparing(Resource::getFilename));
            for (Resource r : resources) {
                jdbc.execute(r.getContentAsString(StandardCharsets.UTF_8));
            }
        }
        migrated = true;
    }

    @Test
    void fullCheckoutRedRefundDriftCheckAndGlPosting() {
        String tenant = "saas-cn";
        String party = "PARTY-1001";

        // 1. Open accounts & topup: CASH_PRINCIPAL +100.00, BONUS +20.00
        accountService.ensureAccounts(tenant, party, "CNY");
        accountService.credit(new AccountChangeCmd(tenant, party, "CASH_PRINCIPAL", Money.cny(10000), "TOPUP", "TOPUP-1", "Initial topup", "topup-p-1"));
        accountService.credit(new AccountChangeCmd(tenant, party, "BONUS", Money.cny(2000), "TOPUP_BONUS", "TOPUP-1", "Promo bonus", "topup-b-1"));

        // 2. Issue blue bill: 120.00 + 80.00 - SAVE50(50.00) = 150.00 (line1 net 90.00, line2 net 60.00)
        BizContext ctx = new BizContext(tenant, party, "ECOMMERCE_ORDER", "ORD-FULL-01");
        BillView blue = writeoffService.issueBlueBill(new IssueBlueBillCmd(
                ctx, "CNY",
                List.of(
                        new BillLineInput("SKU", "SKU-CAM-4K", "4K Camera", 1, 12000, 12000, null, Map.of()),
                        new BillLineInput("ADDON", "SKU-AI-PACK", "AI Pack", 1, 8000, 8000, null, Map.of())
                ),
                5000, "SAVE50", null, null, null, "Combo order", "bill-full-01"
        ));
        assertEquals(15000L, blue.totalMinor());
        assertEquals("OPEN", blue.status());

        // 3. Apply multi-source writeoff: BONUS 20 + CASH_PRINCIPAL 80 + WECHAT 50 = 150
        BillView paid = writeoffService.applyWriteoff(new ApplyWriteoffCmd(
                tenant, blue.billId(),
                List.of(
                        new WriteoffSourceInput("ACCOUNT", "BONUS", null, 2000),
                        new WriteoffSourceInput("ACCOUNT", "CASH_PRINCIPAL", null, 8000),
                        new WriteoffSourceInput("PAYMENT", "WECHAT", null, 5000)
                ),
                "wo-full-01"
        ));
        assertEquals("PAID", paid.status());
        assertEquals(15000L, paid.settledMinor());
        assertEquals(1, writeoffService.listWriteoffRecords(tenant, blue.billId()).size());
        Long discCount = jdbc.queryForObject(
                "SELECT COUNT(*) FROM acc_bill_discount WHERE bill_id = ? AND discount_code = 'SAVE50' AND amount_minor = 5000",
                Long.class, blue.billId()
        );
        assertEquals(1L, discCount);
        Long couponInWriteoff = jdbc.queryForObject(
                "SELECT COUNT(*) FROM acc_writeoff_allocation WHERE bill_id = ? AND source_type = 'COUPON'",
                Long.class, blue.billId()
        );
        assertEquals(0L, couponInWriteoff, "COUPON must be stored in acc_bill_discount, not acc_writeoff_allocation");

        // 4. Red refund line 1 (90.00): priority dismantles WECHAT 50.00 + CASH_PRINCIPAL 40.00 (BONUS stays 0)
        Long line1Id = jdbc.queryForObject("SELECT id FROM acc_bill_line WHERE bill_id = ? AND line_no = 1", Long.class, blue.billId());
        RedRefundView red = writeoffService.redRefundLine(new RedRefundLineCmd(
                tenant, blue.billId(), line1Id, 9000L, "Hardware defective", "red-full-01"
        ));
        assertEquals(9000L, red.refundedMinor());
        assertEquals("PARTIAL_REFUND", red.origBillStatus());

        Map<String, Long> balances = accountService.listBalances(tenant, party, "CNY").stream()
                .collect(Collectors.toMap(AccountBalanceView::accountType, AccountBalanceView::availableMinor));
        assertEquals(6000L, balances.get("CASH_PRINCIPAL")); // 100 - 80 + 40 = 60
        assertEquals(0L, balances.get("BONUS"));             // 20 - 20 = 0 (untouched)

        // 5. Full & incremental zero-drift projection check + indexed T+1 biz_date summary
        DriftHealthReport health = reconciliationService.checkProjectionDrift(tenant);
        assertTrue(health.isHealthy(), "Expected 0 full drift, got: " + health);

        DriftHealthReport incHealth = reconciliationService.checkIncrementalDrift(tenant, OffsetDateTime.now().minusMinutes(5));
        assertTrue(incHealth.isHealthy(), "Expected 0 incremental drift, got: " + incHealth);

        var t1Rows = reconciliationService.queryT1Summary(tenant, LocalDate.now().toString());
        assertFalse(t1Rows.isEmpty(), "Expected T+1 summary rows for today's biz_date");

        // 6. Seed Chart of Accounts & consume Outbox events -> auto posts balanced double-entry vouchers
        glPostingService.ensureDefaultChartOfAccounts(tenant);
        glPostingService.ensureAccount(tenant, "6602", "Admin Expense", "EXPENSE", "DEBIT", false);

        // Verify GL foreign key rejects unregistered account codes
        assertThrows(DataIntegrityViolationException.class, () -> glPostingService.postVoucher(new PostVoucherCmd(
                tenant, LocalDate.now(), "CNY", "MANUAL", null, null,
                List.of(
                        new GlEntrySpec("9999", "DEBIT", 100, "Unknown account"),
                        new GlEntrySpec("1002", "CREDIT", 100, "Bank")
                ),
                "Invalid account code test", "invalid-acct-01"
        )));

        int vouchersPosted = glPostingService.consumePendingOutboxEvents(tenant, 100);
        assertTrue(vouchersPosted >= 7, "Expected at least 7 auto GL vouchers, got: " + vouchersPosted);

        Long pendingOutbox = jdbc.queryForObject(
                "SELECT COUNT(*) FROM acc_outbox_event WHERE tenant_id = ? AND status = 'PENDING'", Long.class, tenant
        );
        assertEquals(0L, pendingOutbox);

        // Verify GL Trial Balance (total debit == total credit) and GL-to-Subledger AR tie-out
        var trialBalance = glReconciliationService.queryTrialBalance(tenant, "CNY");
        assertFalse(trialBalance.isEmpty());
        long sumDr = trialBalance.stream().mapToLong(GlReconciliationService.TrialBalanceRow::debitTotalMinor).sum();
        long sumCr = trialBalance.stream().mapToLong(GlReconciliationService.TrialBalanceRow::creditTotalMinor).sum();
        assertEquals(sumDr, sumCr, "GL trial balance debit must equal credit");

        var tieOut = glReconciliationService.checkSubledgerTieOut(tenant, "1122", "CNY");
        assertTrue(tieOut.balanced(), "Expected GL AR == Subledger open balance, got: " + tieOut);

        // 7. Fiscal period close blocks new postings into closed period & writes audit trail
        LocalDate today = LocalDate.now();
        String ym = today.format(DateTimeFormatter.ofPattern("yyyy-MM"));
        periodCloseService.closePeriod(tenant, ym, "finance-admin");
        assertTrue(periodCloseService.isPeriodClosed(tenant, today));
        assertFalse(auditRecorder.listByEntity(tenant, "PERIOD_CLOSE", ym, 10).isEmpty());

        AccountingException ex = assertThrows(AccountingException.class, () -> glPostingService.postVoucher(new PostVoucherCmd(
                tenant, today, "CNY", "MANUAL", null, null,
                List.of(
                        new GlEntrySpec("6602", "DEBIT", 1000, "Admin expense"),
                        new GlEntrySpec("1002", "CREDIT", 1000, "Bank payment")
                ),
                "Backdated manual voucher", "manual-closed-01"
        )));
        assertEquals(AccountingErrorCode.INVALID_STATE, ex.getErrorCode());
    }
}
