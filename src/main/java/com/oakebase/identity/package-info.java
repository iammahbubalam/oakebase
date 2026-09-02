/**
 * <strong>identity</strong> module — staff accounts, roles, permissions, scope assignments,
 * sessions.
 *
 * <p><strong>This module has no {@code api} package, and that is deliberate.</strong> Every other
 * module publishes one; this one publishes nothing, and nothing may import it —
 * {@code ModuleBoundaryTest} asserts {@code identity.mayNotBeAccessedByAnyLayer()}.
 *
 * <p>The reason is a cycle. Every module needs an authorization check, and {@code identity} already
 * depends on {@code organization} to validate the scopes it assigns roles over. If a business
 * module imported {@code identity} back, the dependency graph would have a cycle and the boundary
 * test would fail — correctly.
 *
 * <p><strong>So the dependency is inverted.</strong> The contract lives in
 * {@code platform.api.security} — {@code AuthorizationService}, {@code PrincipalResolver},
 * {@code CurrentUser}, {@code Permission}, {@code ScopeRef}, {@code TokenIssuer},
 * {@code PasswordHasher} — which every module may depend on. This module supplies the
 * implementations at runtime. A caller writes:
 *
 * <pre>
 * authorization.require(InventoryPermission.ADJUST, ScopeRef.warehouse(id));
 * </pre>
 *
 * <p>and never learns that {@code identity} exists. Adding {@code ecom} later works the same way:
 * it registers its own {@code PrincipalResolver} for {@code CUSTOMER}, and neither module ever
 * references the other.
 *
 * <p>Consequently everything here sits under {@code internal}. Its implementations of the
 * {@code platform.api.security} contracts live in {@code internal.security}, matching where
 * {@code organization} puts its {@code ScopeHierarchy}; {@code internal.web.view} holds HTTP
 * response records rather than {@code api.view}, because they are a wire format for this module's
 * own endpoints and not a contract anyone may call.
 *
 * <p>See {@code docs/plans/02-identity.md} §3 and the spec §5.
 */
package com.oakebase.identity;
