package io.github.newbieking.accounting.core.spi;

import java.util.Map;

/**
 * Transactional Outbox event publisher decoupling online transactions from GL/reconciliation/tax.
 */
public interface AccountingEventPublisher {

    void publish(AccountingEvent event);

    record AccountingEvent(
            String eventId,
            String tenantId,
            String eventType,
            String aggregateType,
            String aggregateId,
            String currency,
            Map<String, Object> payload
    ) {}
}
