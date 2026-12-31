package io.github.newbieking.accounting.core.internal;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.newbieking.accounting.core.exception.AccountingErrorCode;
import io.github.newbieking.accounting.core.exception.AccountingException;
import io.github.newbieking.accounting.core.spi.AuditRecorder;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

/**
 * JDBC implementation persisting immutable audit records into acc_audit_event.
 */
public class JdbcAuditRecorder implements AuditRecorder {

    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;

    public JdbcAuditRecorder(JdbcTemplate jdbc, ObjectMapper mapper) {
        this.jdbc = jdbc;
        this.mapper = mapper;
    }

    @Override
    public void record(AuditEntry entry) {
        try {
            String payloadJson = mapper.writeValueAsString(entry.payload() == null ? Map.of() : entry.payload());
            jdbc.update(
                    """
                    INSERT INTO acc_audit_event (
                        tenant_id, entity_type, entity_id, action,
                        from_status, to_status, actor_id, trace_id, payload
                    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?::jsonb)
                    """,
                    entry.tenantId(), entry.entityType(), entry.entityId(), entry.action(),
                    entry.fromStatus(), entry.toStatus(), entry.actorId(), entry.traceId(), payloadJson
            );
        } catch (Exception e) {
            throw new AccountingException(AccountingErrorCode.SERIALIZATION_ERROR, "Failed to record audit event", e);
        }
    }

    @Override
    public List<AuditEventView> listByEntity(String tenantId, String entityType, String entityId, int limit) {
        if (limit <= 0 || limit > 200) {
            throw new AccountingException(AccountingErrorCode.INVALID_ARGUMENT, "limit must be between 1 and 200");
        }
        return jdbc.query(
                """
                SELECT id, tenant_id, entity_type, entity_id, action,
                       from_status, to_status, actor_id, trace_id, payload::text AS payload_json, created_at
                  FROM acc_audit_event
                 WHERE tenant_id = ? AND entity_type = ? AND entity_id = ?
                 ORDER BY id DESC
                 LIMIT ?
                """,
                (rs, rowNum) -> new AuditEventView(
                        rs.getLong("id"),
                        rs.getString("tenant_id"),
                        rs.getString("entity_type"),
                        rs.getString("entity_id"),
                        rs.getString("action"),
                        rs.getString("from_status"),
                        rs.getString("to_status"),
                        rs.getString("actor_id"),
                        rs.getString("trace_id"),
                        rs.getString("payload_json"),
                        rs.getObject("created_at", OffsetDateTime.class)
                ),
                tenantId, entityType, entityId, limit
        );
    }
}
