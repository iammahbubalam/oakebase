/**
 * <strong>catalog</strong> module — Product, category, unit of measure, tax code and price.
 *
 * <p>Public contract lives in {@code catalog.api}. Everything under {@code catalog.internal}
 * is module-private: no other module may reference it, and the boundary test enforces that.
 *
 * <p>See {@code docs/architecture/02-architecture-specification.md} §5.
 */
package com.oakebase.catalog;
