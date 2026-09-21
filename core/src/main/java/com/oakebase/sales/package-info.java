/**
 * <strong>sales</strong> module — one universal order-to-cash system: {@code SalesOrder} to
 * {@code Delivery} to {@code SalesInvoice} to {@code CustomerReceipt}, walked through either staged
 * (over days, one document per human action) or instantly (one {@code QuickSaleService} call
 * orchestrating the same aggregates back-to-back) — plan 14's own "Why."
 *
 * <p>Public contract lives in {@code sales.api}. Everything under {@code sales.internal} is
 * module-private: no other module may reference it, and the boundary test enforces that.
 *
 * <p>See {@code docs/core/plans/14-sales.md}.
 */
package com.oakebase.sales;
