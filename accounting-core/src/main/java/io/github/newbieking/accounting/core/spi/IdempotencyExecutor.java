package io.github.newbieking.accounting.core.spi;

import java.util.function.Supplier;

/**
 * Idempotency execution guard backed by row-level lock and SHA-256 request fingerprint.
 */
public interface IdempotencyExecutor {

    <T> IdempotentResult<T> execute(
            String tenantId,
            String scope,
            String idempotencyKey,
            Object requestPayload,
            Class<T> responseType,
            Supplier<T> action
    );

    record IdempotentResult<T>(boolean replayed, T data) {}
}
