/**
 * <strong>platform</strong> module — Cross-cutting mechanics: error model, idempotency, audit log, document sequences, outbox.
 *
 * <p>Public contract lives in {@code platform.api}. Everything under {@code platform.internal}
 * is module-private: no other module may reference it, and the boundary test enforces that.
 *
 * <p>See {@code docs/architecture/02-architecture-specification.md} §5.
 */
package com.oakebase.platform;
