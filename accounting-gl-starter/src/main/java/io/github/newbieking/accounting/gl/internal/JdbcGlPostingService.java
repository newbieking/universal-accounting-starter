package io.github.newbieking.accounting.gl.internal;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.newbieking.accounting.core.exception.AccountingErrorCode;
import io.github.newbieking.accounting.core.exception.AccountingException;
import io.github.newbieking.accounting.core.model.Money;
import io.github.newbieking.accounting.core.spi.AccountingEventPublisher.AccountingEvent;
import io.github.newbieking.accounting.core.spi.DocumentNoGenerator;
import io.github.newbieking.accounting.core.spi.IdempotencyExecutor;
import io.github.newbieking.accounting.gl.api.GlPostingService;
import io.github.newbieking.accounting.gl.api.PeriodCloseService;
import io.github.newbieking.accounting.gl.spi.AccountingRuleEngine;
import io.github.newbieking.accounting.gl.spi.AccountingRuleEngine.GlEntrySpec;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;

public class JdbcGlPostingService implements GlPostingService {

    private static final DateTimeFormatter YM_FMT = DateTimeFormatter.ofPattern("yyyy-MM");

    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;
    private final IdempotencyExecutor idempotency;
    private final DocumentNoGenerator noGenerator;
    private final PeriodCloseService periodCloseService;
    private final AccountingRuleEngine ruleEngine;

    public JdbcGlPostingService(
            JdbcTemplate jdbc,
            ObjectMapper mapper,
            IdempotencyExecutor idempotency,
            DocumentNoGenerator noGenerator,
            PeriodCloseService periodCloseService,
            AccountingRuleEngine ruleEngine
    ) {
        this.jdbc = jdbc;
        this.mapper = mapper;
        this.idempotency = idempotency;
        this.noGenerator = noGenerator;
        this.periodCloseService = periodCloseService;
        this.ruleEngine = ruleEngine;
    }

    @Override
    @Transactional
    public void ensureAccount(String tenantId, String accountCode, String accountName, String category, String normalSide, boolean isControl) {
        jdbc.update(
                """
                INSERT INTO acc_gl_account (tenant_id, account_code, account_name, category, normal_side, is_control)
                VALUES (?, ?, ?, ?, ?, ?)
                ON CONFLICT (tenant_id, account_code) DO NOTHING
                """,
                tenantId, accountCode, accountName, category, normalSide, isControl
        );
    }

    @Override
    @Transactional
    public void ensureDefaultChartOfAccounts(String tenantId) {
        ensureAccount(tenantId, DefaultAccountingRuleEngine.ACCT_BANK, "Bank / External Channel Deposit", "ASSET", "DEBIT", false);
        ensureAccount(tenantId, DefaultAccountingRuleEngine.ACCT_AR, "Accounts Receivable", "ASSET", "DEBIT", true);
        ensureAccount(tenantId, DefaultAccountingRuleEngine.ACCT_PREPAYMENT, "Unearned Revenue / Prepayment", "LIABILITY", "CREDIT", false);
        ensureAccount(tenantId, DefaultAccountingRuleEngine.ACCT_OUTPUT_TAX, "Output VAT Payable", "LIABILITY", "CREDIT", false);
        ensureAccount(tenantId, DefaultAccountingRuleEngine.ACCT_REVENUE, "Main Operating Revenue", "REVENUE", "CREDIT", false);
        ensureAccount(tenantId, DefaultAccountingRuleEngine.ACCT_MARKETING_EXPENSE, "Marketing Bonus Expense", "EXPENSE", "DEBIT", false);
    }

    @Override
    @Transactional
    public VoucherView postVoucher(PostVoucherCmd cmd) {
        if (cmd.entries() == null || cmd.entries().size() < 2) {
            throw new AccountingException(AccountingErrorCode.INVALID_ARGUMENT, "Double-entry voucher requires at least 2 entries");
        }
        String currency = new Money(0, cmd.currency()).currency();

        return idempotency.execute(
                cmd.tenantId(), "GL_POST_VOUCHER", cmd.idempotencyKey(), cmd, VoucherView.class,
                () -> {
                    if (periodCloseService.isPeriodClosed(cmd.tenantId(), cmd.bizDate())) {
                        throw new AccountingException(AccountingErrorCode.INVALID_STATE,
                                "Fiscal period is CLOSED for bizDate: " + cmd.bizDate());
                    }

                    long totalDebit = 0;
                    long totalCredit = 0;
                    for (GlEntrySpec entry : cmd.entries()) {
                        if (entry.amountMinor() <= 0) {
                            throw new AccountingException(AccountingErrorCode.INVALID_ARGUMENT, "GL entry amountMinor must be > 0");
                        }
                        if ("DEBIT".equals(entry.side())) {
                            totalDebit = Math.addExact(totalDebit, entry.amountMinor());
                        } else if ("CREDIT".equals(entry.side())) {
                            totalCredit = Math.addExact(totalCredit, entry.amountMinor());
                        } else {
                            throw new AccountingException(AccountingErrorCode.INVALID_ARGUMENT, "Invalid GL side: " + entry.side());
                        }
                        if ("MANUAL".equals(cmd.sourceType())) {
                            assertNotControlAccount(cmd.tenantId(), entry.accountCode());
                        }
                    }

                    if (totalDebit != totalCredit) {
                        throw new AccountingException(AccountingErrorCode.INVALID_ARGUMENT,
                                "Unbalanced voucher: DEBIT(" + totalDebit + ") != CREDIT(" + totalCredit + ")");
                    }

                    String voucherNo = noGenerator.nextNo(cmd.tenantId(), "VCH");
                    String periodYm = cmd.bizDate().format(YM_FMT);

                    long voucherId = jdbc.queryForObject(
                            """
                            INSERT INTO acc_gl_voucher (
                                tenant_id, voucher_no, biz_date, period_ym, currency,
                                source_type, source_event_id, reversed_voucher_id,
                                total_debit_minor, total_credit_minor, memo
                            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                            RETURNING id
                            """,
                            Long.class,
                            cmd.tenantId(), voucherNo, cmd.bizDate(), periodYm, currency,
                            cmd.sourceType(), cmd.sourceEventId(), cmd.reversedVoucherId(),
                            totalDebit, totalCredit, cmd.memo()
                    );

                    for (int i = 0; i < cmd.entries().size(); i++) {
                        GlEntrySpec e = cmd.entries().get(i);
                        jdbc.update(
                                """
                                INSERT INTO acc_gl_entry (
                                    tenant_id, voucher_id, line_no, account_code, side, currency, amount_minor, summary, party_id, bill_id
                                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                                """,
                                cmd.tenantId(), voucherId, i + 1, e.accountCode(), e.side(), currency, e.amountMinor(), e.summary(), e.partyId(), e.billId()
                        );
                    }

                    return new VoucherView(voucherId, voucherNo, periodYm, currency, totalDebit, totalCredit);
                }
        ).data();
    }

    @Override
    @Transactional
    public VoucherView reverseVoucher(ReverseVoucherCmd cmd) {
        List<Map<String, Object>> vRows = jdbc.queryForList(
                "SELECT * FROM acc_gl_voucher WHERE tenant_id = ? AND id = ? FOR UPDATE",
                cmd.tenantId(), cmd.voucherId()
        );
        if (vRows.isEmpty()) {
            throw new AccountingException(AccountingErrorCode.NOT_FOUND, "GL voucher not found: " + cmd.voucherId());
        }
        Map<String, Object> orig = vRows.get(0);
        String currency = ((String) orig.get("currency")).trim();

        List<GlEntrySpec> reversedEntries = jdbc.query(
                "SELECT account_code, side, amount_minor, summary, party_id, bill_id FROM acc_gl_entry WHERE voucher_id = ? ORDER BY line_no",
                (rs, i) -> new GlEntrySpec(
                        rs.getString("account_code"),
                        "DEBIT".equals(rs.getString("side")) ? "CREDIT" : "DEBIT",
                        rs.getLong("amount_minor"),
                        "Reversal: " + rs.getString("summary"),
                        rs.getString("party_id"),
                        (Long) rs.getObject("bill_id")
                ),
                cmd.voucherId()
        );

        return postVoucher(new PostVoucherCmd(
                cmd.tenantId(), cmd.reversalDate(), currency, "REVERSAL",
                null, cmd.voucherId(), reversedEntries,
                "FB08 reversal of " + orig.get("voucher_no") + ": " + cmd.reason(),
                cmd.idempotencyKey()
        ));
    }

    @Override
    @Transactional
    public int consumePendingOutboxEvents(String tenantId, int batchSize) {
        int limit = Math.max(1, Math.min(batchSize, 500));
        List<Map<String, Object>> rows = jdbc.queryForList(
                """
                SELECT id, event_id, tenant_id, event_type, aggregate_type, aggregate_id, currency, payload::text AS payload_json, created_at
                  FROM acc_outbox_event
                 WHERE tenant_id = ? AND status = 'PENDING'
                 ORDER BY id ASC
                 LIMIT ?
                   FOR UPDATE SKIP LOCKED
                """,
                tenantId, limit
        );

        int posted = 0;
        for (Map<String, Object> row : rows) {
            long outboxId = ((Number) row.get("id")).longValue();
            String eventId = (String) row.get("event_id");
            String currency = ((String) row.get("currency")).trim();
            LocalDate bizDate = ((Timestamp) row.get("created_at")).toInstant().atOffset(ZoneOffset.UTC).toLocalDate();

            try {
                Map<String, Object> payload = mapper.readValue((String) row.get("payload_json"), new TypeReference<>() {});
                AccountingEvent event = new AccountingEvent(
                        eventId, tenantId, (String) row.get("event_type"),
                        (String) row.get("aggregate_type"), (String) row.get("aggregate_id"),
                        currency, payload
                );

                List<GlEntrySpec> entries = ruleEngine.resolveEntries(event);
                if (!entries.isEmpty()) {
                    postVoucher(new PostVoucherCmd(
                            tenantId, bizDate, currency, "AUTO", eventId, null, entries,
                            "Auto GL from " + event.eventType() + " (" + event.aggregateId() + ")",
                            "OUTBOX:" + eventId
                    ));
                    posted++;
                }

                jdbc.update(
                        "UPDATE acc_outbox_event SET status = 'PUBLISHED', published_at = now(), last_error = NULL WHERE id = ?",
                        outboxId
                );
            } catch (Exception ex) {
                String err = ex.getMessage() == null ? ex.getClass().getSimpleName() : ex.getMessage();
                if (err.length() > 480) {
                    err = err.substring(0, 480);
                }
                jdbc.update(
                        """
                        UPDATE acc_outbox_event
                           SET retry_count = retry_count + 1,
                               status = CASE WHEN retry_count + 1 >= 3 THEN 'FAILED' ELSE 'PENDING' END,
                               last_error = ?
                         WHERE id = ?
                        """,
                        err, outboxId
                );
            }
        }
        return posted;
    }

    private void assertNotControlAccount(String tenantId, String accountCode) {
        List<Boolean> controlFlags = jdbc.queryForList(
                "SELECT is_control FROM acc_gl_account WHERE tenant_id = ? AND account_code = ?",
                Boolean.class, tenantId, accountCode
        );
        if (!controlFlags.isEmpty() && Boolean.TRUE.equals(controlFlags.get(0))) {
            throw new AccountingException(AccountingErrorCode.INVALID_STATE,
                    "Direct MANUAL posting to control account is forbidden: " + accountCode);
        }
    }
}
