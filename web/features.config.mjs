// The shape of src/features, in one place. Read by eslint.config.mjs (area boundaries) and by
// scripts/new-object.mjs (the generator), so the rules and the generator can never disagree.
// See docs/web/architecture/folder-structure.md.

/**
 * Areas and which other areas each may import (public entry points only). Mirrors the backend's
 * module map in CLAUDE.md: dependencies flow down only, `sales` and `purchasing` never meet.
 * A new area is added here first — the generator refuses an area this map does not know.
 */
export const FEATURE_DEPENDENCIES = {
  organization: [],
  identity: ["organization"],
  catalog: ["organization"],
  customer: ["organization"],
  supplier: ["organization"],
  inventory: ["catalog", "organization"],
  accounting: ["organization"],
  purchasing: ["inventory", "accounting", "catalog", "supplier", "organization"],
  sales: ["inventory", "accounting", "catalog", "customer", "organization"],
  audit: ["identity", "organization"],
};

export const AREAS = Object.keys(FEATURE_DEPENDENCIES);

/**
 * Where generated routes go. Becomes "src/app/(app)/[org]" when the organization moves into the
 * URL (W-011 / W-023, ADR-013) — change it here and the generator follows.
 */
export const ROUTE_ROOT = "src/app/(app)";
