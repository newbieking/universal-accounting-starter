package io.github.newbieking.accounting.core.spi;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

/**
 * SPI for immutable append-only accounting audit events.
 */
public interface AuditRecorder {

    void record(AuditEntry entry);

    List<AuditEventView> listByEntity(String tenantId, String entityType, String entityId, int limit);

    record AuditEntry(
            String tenantId,
            String entityType,
            String entityId,
            String action,
            String fromStatus,
            String toStatus,
            String actorId,
            String traceId,
            Map<String, Object> payload
    ) {}

    record AuditEventView(
            long id,
            String tenantId,
            String entityType,
            String entityId,
            String action,
            String fromStatus,
            String toStatus,
            String actorId,
            String traceId,
            String payloadJson,
            OffsetDateTime createdAt
    ) {}
}
