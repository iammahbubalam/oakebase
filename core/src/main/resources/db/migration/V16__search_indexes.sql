-- ?q= search on the product, customer and supplier lists (core plan 19c): code STARTS WITH the text,
-- or name CONTAINS it, case-insensitively. Both predicates are written in the queries exactly as
-- the index expressions below — lower(code) LIKE 'x%', lower(name) LIKE '%x%' — or no index is used.
--
-- Measured before choosing (plan 19c, PostgreSQL 18.6, 100 000 products in one organization,
-- LIMIT 51): a rare term took 49.4 ms with only the (organization_id, code) index, walking every
-- row; 0.56 ms with these two, as a BitmapOr of both. A common term stays on the code index either
-- way (0.33 ms), so the new indexes cost the common case nothing.
--
-- pg_trgm is a *trusted* extension on this PostgreSQL (pg_available_extension_versions.trusted),
-- so the database owner creates it without superuser — this runs on a managed Postgres too.
-- text_pattern_ops because the database collation is not C: a plain btree cannot serve
-- LIKE 'x%' under a non-C collation.

CREATE EXTENSION IF NOT EXISTS pg_trgm WITH SCHEMA public;

CREATE INDEX product_code_search_idx  ON catalog.product   (organization_id, lower(code) text_pattern_ops);
CREATE INDEX product_name_search_idx  ON catalog.product   USING gin (lower(name) gin_trgm_ops);

CREATE INDEX customer_code_search_idx ON customer.customer (organization_id, lower(code) text_pattern_ops);
CREATE INDEX customer_name_search_idx ON customer.customer USING gin (lower(name) gin_trgm_ops);

CREATE INDEX supplier_code_search_idx ON supplier.supplier (organization_id, lower(code) text_pattern_ops);
CREATE INDEX supplier_name_search_idx ON supplier.supplier USING gin (lower(name) gin_trgm_ops);
