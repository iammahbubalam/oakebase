/**
 * <strong>identity</strong> module — Users, roles, permissions and scope assignments.
 *
 * <p>Public contract lives in {@code identity.api}. Everything under {@code identity.internal}
 * is module-private: no other module may reference it, and the boundary test enforces that.
 *
 * <p>See {@code docs/architecture/02-architecture-specification.md} §5.
 */
package com.oakebase.identity;
