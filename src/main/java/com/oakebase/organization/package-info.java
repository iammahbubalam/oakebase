/**
 * <strong>organization</strong> module — Organization, branch and warehouse. The structural spine every other module scopes to.
 *
 * <p>Public contract lives in {@code organization.api}. Everything under {@code organization.internal}
 * is module-private: no other module may reference it, and the boundary test enforces that.
 *
 * <p>See {@code docs/architecture/02-architecture-specification.md} §5.
 */
package com.oakebase.organization;
