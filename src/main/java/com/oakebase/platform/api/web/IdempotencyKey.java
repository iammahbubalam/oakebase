package com.oakebase.platform.api.web;

import com.oakebase.platform.api.error.CommonError;
import com.oakebase.platform.api.error.DomainException;

/**
 * Parses the {@code Idempotency-Key} header. Same shape as {@link ETag} — a controller extracts
 * the raw value here and hands it to the application service, which is where
 * {@link com.oakebase.platform.api.idempotency.IdempotencyGuard} actually uses it,
 * inside its own transaction.
 */
public final class IdempotencyKey {

    private IdempotencyKey() {
    }

    /** @throws DomainException {@code COMMON.IDEMPOTENCY_KEY_REQUIRED} (428) if blank or absent */
    public static String require(String header) {
        if (header == null || header.isBlank()) {
            throw new DomainException(CommonError.IDEMPOTENCY_KEY_REQUIRED,
                    CommonError.IDEMPOTENCY_KEY_REQUIRED.description());
        }
        return header.trim();
    }
}
