package io.github.newbieking.accounting.core.internal;

import io.github.newbieking.accounting.core.exception.AccountingErrorCode;
import io.github.newbieking.accounting.core.exception.AccountingException;
import io.github.newbieking.accounting.core.spi.IdempotencyExecutor;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.JdbcTemplate;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

public class JdbcIdempotencyExecutor implements IdempotencyExecutor {

    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;

    public JdbcIdempotencyExecutor(JdbcTemplate jdbc, ObjectMapper mapper) {
        this.jdbc = jdbc;
        this.mapper = mapper;
    }

    @Override
    public <T> IdempotentResult<T> execute(
            String tenantId,
            String scope,
            String idempotencyKey,
            Object requestPayload,
            Class<T> responseType,
            Supplier<T> action
    ) {
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            return new IdempotentResult<>(false, action.get());
        }
        String key = idempotencyKey.trim();
        String hash = sha256(requestPayload);

        List<Map<String, Object>> existing = jdbc.queryForList(
                """
                SELECT request_hash, response_json::text AS resp
                  FROM acc_idempotency_record
                 WHERE tenant_id = ? AND scope = ? AND idempotency_key = ?
                   FOR UPDATE
                """,
                tenantId, scope, key
        );
        if (!existing.isEmpty()) {
            String prevHash = (String) existing.get(0).get("request_hash");
            if (!hash.equals(prevHash)) {
                throw new AccountingException(
                        AccountingErrorCode.IDEMPOTENCY_CONFLICT,
                        "Idempotency key '" + key + "' already bound to a different request payload"
                );
            }
            try {
                T cached = mapper.readValue((String) existing.get(0).get("resp"), responseType);
                return new IdempotentResult<>(true, cached);
            } catch (Exception e) {
                throw new AccountingException(AccountingErrorCode.SERIALIZATION_ERROR, "Failed to deserialize cached response", e);
            }
        }

        T fresh = action.get();
        try {
            String json = mapper.writeValueAsString(fresh);
            jdbc.update(
                    """
                    INSERT INTO acc_idempotency_record (tenant_id, scope, idempotency_key, request_hash, response_json)
                    VALUES (?, ?, ?, ?, ?::jsonb)
                    """,
                    tenantId, scope, key, hash, json
            );
        } catch (Exception e) {
            throw new AccountingException(AccountingErrorCode.SERIALIZATION_ERROR, "Failed to persist idempotency record", e);
        }
        return new IdempotentResult<>(false, fresh);
    }

    private String sha256(Object payload) {
        try {
            byte[] bytes = mapper.writeValueAsString(payload).getBytes(StandardCharsets.UTF_8);
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(bytes);
            StringBuilder sb = new StringBuilder(64);
            for (byte b : digest) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (Exception e) {
            throw new AccountingException(AccountingErrorCode.SERIALIZATION_ERROR, "Failed to hash request payload", e);
        }
    }
}
