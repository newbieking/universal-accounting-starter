package io.github.newbieking.accounting.writeoff.internal;

import io.github.newbieking.accounting.core.exception.AccountingErrorCode;
import io.github.newbieking.accounting.core.exception.AccountingException;
import io.github.newbieking.accounting.core.spi.AccountingEventPublisher;
import io.github.newbieking.accounting.core.spi.AccountingEventPublisher.AccountingEvent;
import io.github.newbieking.accounting.core.spi.IdempotencyExecutor;
import io.github.newbieking.accounting.writeoff.api.SourceAccountService;
import io.github.newbieking.accounting.writeoff.spi.AccountTypePolicy;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;

public class JdbcSourceAccountService implements SourceAccountService {

    private final JdbcTemplate jdbc;
    private final IdempotencyExecutor idempotency;
    private final AccountingEventPublisher eventPublisher;
    private final AccountTypePolicy accountTypePolicy;

    public JdbcSourceAccountService(
            JdbcTemplate jdbc,
            IdempotencyExecutor idempotency,
            AccountingEventPublisher eventPublisher,
            AccountTypePolicy accountTypePolicy
    ) {
        this.jdbc = jdbc;
        this.idempotency = idempotency;
        this.eventPublisher = eventPublisher;
        this.accountTypePolicy = accountTypePolicy;
    }

    @Override
    @Transactional
    public void ensureAccounts(String tenantId, String partyId, String currency) {
        String cur = currency.trim().toUpperCase();
        for (String accountType : accountTypePolicy.supportedAccountTypes()) {
            boolean withdrawable = accountTypePolicy.isWithdrawable(accountType);
            if ("BONUS".equalsIgnoreCase(accountType) && withdrawable) {
                throw new AccountingException(AccountingErrorCode.WITHDRAWAL_FORBIDDEN, "BONUS account must never be withdrawable");
            }
            jdbc.update(
                    """
                    INSERT INTO acc_source_account (tenant_id, party_id, account_type, currency, available_minor, frozen_minor, withdrawable)
                    VALUES (?, ?, ?, ?, 0, 0, ?)
                    ON CONFLICT (tenant_id, party_id, account_type, currency) DO NOTHING
                    """,
                    tenantId, partyId, accountType, cur, withdrawable
            );
        }
    }

    @Override
    @Transactional
    public AccountTxnView credit(AccountChangeCmd cmd) {
        return changeBalance(cmd, "CREDIT");
    }

    @Override
    @Transactional
    public AccountTxnView debit(AccountChangeCmd cmd) {
        return changeBalance(cmd, "DEBIT");
    }

    @Override
    public List<AccountBalanceView> listBalances(String tenantId, String partyId, String currency) {
        return jdbc.query(
                """
                SELECT id, account_type, currency, available_minor, frozen_minor, withdrawable
                  FROM acc_source_account
                 WHERE tenant_id = ? AND party_id = ? AND currency = ?
                 ORDER BY id
                """,
                (rs, i) -> new AccountBalanceView(
                        rs.getLong("id"),
                        rs.getString("account_type"),
                        rs.getString("currency").trim(),
                        rs.getLong("available_minor"),
                        rs.getLong("frozen_minor"),
                        rs.getBoolean("withdrawable")
                ),
                tenantId, partyId, currency.trim().toUpperCase()
        );
    }

    private AccountTxnView changeBalance(AccountChangeCmd cmd, String direction) {
        cmd.amount().requirePositive("amount");
        String scope = "ACCOUNT_" + direction;

        return idempotency.execute(
                cmd.tenantId(), scope, cmd.idempotencyKey(), cmd, AccountTxnView.class,
                () -> {
                    List<Map<String, Object>> rows = jdbc.queryForList(
                            """
                            SELECT id, available_minor
                              FROM acc_source_account
                             WHERE tenant_id = ? AND party_id = ? AND account_type = ? AND currency = ?
                               FOR UPDATE
                            """,
                            cmd.tenantId(), cmd.partyId(), cmd.accountType(), cmd.amount().currency()
                    );
                    if (rows.isEmpty()) {
                        throw new AccountingException(AccountingErrorCode.NOT_FOUND,
                                "Source account not found: " + cmd.accountType() + "/" + cmd.amount().currency());
                    }
                    long accountId = ((Number) rows.get(0).get("id")).longValue();
                    long currentBal = ((Number) rows.get(0).get("available_minor")).longValue();
                    long delta = cmd.amount().minor();
                    long newBal;

                    if ("DEBIT".equals(direction)) {
                        if (currentBal < delta) {
                            throw new AccountingException(AccountingErrorCode.INSUFFICIENT_BALANCE,
                                    "Insufficient balance in " + cmd.accountType() + ": available=" + currentBal + ", required=" + delta);
                        }
                        newBal = currentBal - delta;
                    } else {
                        newBal = Math.addExact(currentBal, delta);
                    }

                    jdbc.update(
                            "UPDATE acc_source_account SET available_minor = ?, version = version + 1, updated_at = now() WHERE id = ?",
                            newBal, accountId
                    );

                    long txnId = jdbc.queryForObject(
                            """
                            INSERT INTO acc_account_transaction (
                                tenant_id, account_id, party_id, account_type, currency,
                                direction, amount_minor, balance_after_minor, ref_type, ref_id, memo
                            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                            RETURNING id
                            """,
                            Long.class,
                            cmd.tenantId(), accountId, cmd.partyId(), cmd.accountType(), cmd.amount().currency(),
                            direction, delta, newBal, cmd.refType(), cmd.refId(), cmd.memo()
                    );

                    String eventType = "CREDIT".equals(direction) ? "ACCOUNT_CREDITED" : "ACCOUNT_DEBITED";
                    eventPublisher.publish(new AccountingEvent(
                            null, cmd.tenantId(), eventType, "SOURCE_ACCOUNT", String.valueOf(accountId),
                            cmd.amount().currency(),
                            Map.of("txnId", txnId, "partyId", cmd.partyId(), "accountType", cmd.accountType(),
                                    "amountMinor", delta, "balanceAfterMinor", newBal, "refType", cmd.refType(), "refId", cmd.refId())
                    ));

                    return new AccountTxnView(txnId, accountId, cmd.accountType(), direction, delta, newBal);
                }
        ).data();
    }
}
