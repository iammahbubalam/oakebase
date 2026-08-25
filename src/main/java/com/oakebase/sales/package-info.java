/**
 * <strong>sales</strong> module — Sales order to delivery to invoice to receipt.
 *
 * <p>Public contract lives in {@code sales.api}. Everything under {@code sales.internal}
 * is module-private: no other module may reference it, and the boundary test enforces that.
 *
 * <p>See {@code docs/architecture/02-architecture-specification.md} §5.
 */
package com.oakebase.sales;
