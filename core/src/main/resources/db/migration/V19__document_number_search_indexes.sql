-- ?q= on the nine document lists (core plan 34, F-009): the document number CONTAINS the text, case-insensitively,
-- so "0421" finds SINV-0421. Each predicate is written in the queries exactly as the index expression below,
-- lower(<column>) LIKE '%x%', or no index is used (the lesson of V16 / plan 19c); pg_trgm is installed by V16.
--
-- The first migration after launch (2026-10-17), so it follows docs/core/MIGRATIONS.md: indexes only, nothing
-- else in the file, and CONCURRENTLY so a populated table keeps taking writes while they build. Flyway sees
-- CREATE INDEX CONCURRENTLY and runs the file outside a transaction on its own - which is why this file may hold
-- nothing that needs one. IF NOT EXISTS makes a half-finished run safe to repeat (a failed concurrent build
-- leaves an INVALID index behind: drop it by hand, then run this again).

CREATE INDEX CONCURRENTLY IF NOT EXISTS sales_order_no_search_idx          ON sales.sales_order            USING gin (lower(order_no)    gin_trgm_ops);
CREATE INDEX CONCURRENTLY IF NOT EXISTS delivery_no_search_idx             ON sales.delivery               USING gin (lower(delivery_no) gin_trgm_ops);
CREATE INDEX CONCURRENTLY IF NOT EXISTS sales_invoice_no_search_idx        ON sales.sales_invoice          USING gin (lower(invoice_no)  gin_trgm_ops);
CREATE INDEX CONCURRENTLY IF NOT EXISTS customer_receipt_no_search_idx     ON sales.customer_receipt       USING gin (lower(receipt_no)  gin_trgm_ops);

CREATE INDEX CONCURRENTLY IF NOT EXISTS purchase_order_no_search_idx       ON purchasing.purchase_order    USING gin (lower(po_no)       gin_trgm_ops);
CREATE INDEX CONCURRENTLY IF NOT EXISTS goods_receipt_no_search_idx        ON purchasing.goods_receipt     USING gin (lower(grn_no)      gin_trgm_ops);
CREATE INDEX CONCURRENTLY IF NOT EXISTS supplier_invoice_no_search_idx     ON purchasing.supplier_invoice  USING gin (lower(invoice_no)  gin_trgm_ops);
CREATE INDEX CONCURRENTLY IF NOT EXISTS supplier_invoice_ref_search_idx    ON purchasing.supplier_invoice  USING gin (lower(supplier_invoice_no) gin_trgm_ops);
CREATE INDEX CONCURRENTLY IF NOT EXISTS supplier_payment_no_search_idx     ON purchasing.supplier_payment  USING gin (lower(payment_no)  gin_trgm_ops);
CREATE INDEX CONCURRENTLY IF NOT EXISTS direct_purchase_ref_search_idx     ON purchasing.direct_purchase   USING gin (lower(reference_no) gin_trgm_ops);
