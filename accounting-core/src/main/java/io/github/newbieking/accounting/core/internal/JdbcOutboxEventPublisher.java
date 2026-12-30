package io.github.newbieking.accounting.core.internal;

import io.github.newbieking.accounting.core.exception.AccountingErrorCode;
import io.github.newbieking.accounting.core.exception.AccountingException;
import io.github.newbieking.accounting.core.spi.AccountingEventPublisher;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.UUID;

public class JdbcOutboxEventPublisher implements AccountingEventPublisher {

    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;

    public JdbcOutboxEventPublisher(JdbcTemplate jdbc, ObjectMapper mapper) {
        this.jdbc = jdbc;
        this.mapper = mapper;
    }

    @Override
    public void publish(AccountingEvent event) {
        String eventId = (event.eventId() == null || event.eventId().isBlank())
                ? UUID.randomUUID().toString()
                : event.eventId();
        try {
            String payloadJson = mapper.writeValueAsString(event.payload());
            jdbc.update(
                    """
                    INSERT INTO acc_outbox_event (
                        event_id, tenant_id, event_type, aggregate_type, aggregate_id, currency, payload
                    ) VALUES (?, ?, ?, ?, ?, ?, ?::jsonb)
                    """,
                    eventId, event.tenantId(), event.eventType(),
                    event.aggregateType(), event.aggregateId(), event.currency(), payloadJson
            );
        } catch (Exception e) {
            throw new AccountingException(AccountingErrorCode.SERIALIZATION_ERROR, "Failed to persist outbox event", e);
        }
    }
}
