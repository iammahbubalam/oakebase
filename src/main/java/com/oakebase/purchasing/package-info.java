/**
 * <strong>purchasing</strong> module — Purchase order to goods receipt to supplier invoice to payment.
 *
 * <p>Public contract lives in {@code purchasing.api}. Everything under {@code purchasing.internal}
 * is module-private: no other module may reference it, and the boundary test enforces that.
 *
 * <p>See {@code docs/architecture/02-architecture-specification.md} §5.
 */
package com.oakebase.purchasing;
