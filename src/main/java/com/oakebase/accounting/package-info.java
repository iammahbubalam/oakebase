/**
 * <strong>accounting</strong> module — Chart of accounts, fiscal periods, journal and AR/AP subledgers. Source of truth for money.
 *
 * <p>Public contract lives in {@code accounting.api}. Everything under {@code accounting.internal}
 * is module-private: no other module may reference it, and the boundary test enforces that.
 *
 * <p>See {@code docs/architecture/02-architecture-specification.md} §5.
 */
package com.oakebase.accounting;
