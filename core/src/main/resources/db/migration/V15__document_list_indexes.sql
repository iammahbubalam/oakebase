-- Document lists (core plan 18d/18e): every document list reads one organization's rows newest
-- first by (occurred_at, id) and pages with a row comparison on the same pair
-- (DocumentKeyset, and the sales/purchase order lists). This index is exactly that order, so a
-- page is an index range scan that stops after limit + 1 rows, however large the table grows.
-- Optional filters (location, customer, supplier, order) are applied on top; if one of them turns out
-- to be selective and hot, it earns its own (filter, occurred_at DESC, id DESC) index then, measured.

CREATE INDEX sales_order_list_idx        ON sales.sales_order             (organization_id, occurred_at DESC, id DESC);
CREATE INDEX delivery_list_idx           ON sales.delivery                (organization_id, occurred_at DESC, id DESC);
CREATE INDEX sales_invoice_list_idx      ON sales.sales_invoice           (organization_id, occurred_at DESC, id DESC);
CREATE INDEX customer_receipt_list_idx   ON sales.customer_receipt        (organization_id, occurred_at DESC, id DESC);

CREATE INDEX purchase_order_list_idx     ON purchasing.purchase_order     (organization_id, occurred_at DESC, id DESC);
CREATE INDEX goods_receipt_list_idx      ON purchasing.goods_receipt      (organization_id, occurred_at DESC, id DESC);
CREATE INDEX supplier_invoice_list_idx   ON purchasing.supplier_invoice   (organization_id, occurred_at DESC, id DESC);
CREATE INDEX supplier_payment_list_idx   ON purchasing.supplier_payment   (organization_id, occurred_at DESC, id DESC);
CREATE INDEX direct_purchase_list_idx    ON purchasing.direct_purchase    (organization_id, occurred_at DESC, id DESC);

-- The journal already had (organization_id, occurred_at); the list index is the same prefix plus
-- id, so it serves every query the old one did and the old one is dropped rather than kept twice.
CREATE INDEX journal_entry_list_idx      ON accounting.journal_entry      (organization_id, occurred_at DESC, id DESC);
DROP INDEX accounting.journal_entry_org_occurred_idx;

-- By place (core plan 25): the list a store manager or a regional manager asks for, narrowed to one location or one
-- org unit (and the units beneath it). Measured: without these a narrowed page filters the whole organization's
-- documents row by row. The org-unit index is partial - a company with no org units stamps none.
CREATE INDEX sales_order_location_idx      ON sales.sales_order        (location_id, occurred_at DESC, id DESC);
CREATE INDEX delivery_list_location_idx    ON sales.delivery           (location_id, occurred_at DESC, id DESC);
CREATE INDEX sales_invoice_location_idx    ON sales.sales_invoice      (location_id, occurred_at DESC, id DESC);
CREATE INDEX customer_receipt_location_idx ON sales.customer_receipt   (location_id, occurred_at DESC, id DESC);
CREATE INDEX goods_receipt_location_idx    ON purchasing.goods_receipt (location_id, occurred_at DESC, id DESC);
CREATE INDEX direct_purchase_location_idx  ON purchasing.direct_purchase (location_id, occurred_at DESC, id DESC);

CREATE INDEX sales_order_org_unit_idx      ON sales.sales_order        (org_unit_id, occurred_at DESC, id DESC) WHERE org_unit_id IS NOT NULL;
CREATE INDEX delivery_org_unit_idx         ON sales.delivery           (org_unit_id, occurred_at DESC, id DESC) WHERE org_unit_id IS NOT NULL;
CREATE INDEX sales_invoice_org_unit_idx    ON sales.sales_invoice      (org_unit_id, occurred_at DESC, id DESC) WHERE org_unit_id IS NOT NULL;
CREATE INDEX customer_receipt_org_unit_idx ON sales.customer_receipt   (org_unit_id, occurred_at DESC, id DESC) WHERE org_unit_id IS NOT NULL;
CREATE INDEX goods_receipt_org_unit_idx    ON purchasing.goods_receipt (org_unit_id, occurred_at DESC, id DESC) WHERE org_unit_id IS NOT NULL;
CREATE INDEX direct_purchase_org_unit_idx  ON purchasing.direct_purchase (org_unit_id, occurred_at DESC, id DESC) WHERE org_unit_id IS NOT NULL;
