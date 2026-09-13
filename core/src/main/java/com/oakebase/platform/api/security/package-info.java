/**
 * The authorization contract every module depends on, and the only part of security any of them
 * may import.
 *
 * <p>Three interfaces here are the extension points that keep the system open:
 *
 * <ul>
 *   <li>{@link com.oakebase.platform.api.security.PermissionCatalog} — a module
 *       declares its own capabilities. {@code identity} never imports the enum, and the boundary
 *       test would fail the build if it tried.</li>
 *   <li>{@link com.oakebase.platform.api.security.ScopeHierarchy} — the module that
 *       owns a kind of scope explains how it nests. A new scope type is one enum constant and one
 *       implementation.</li>
 *   <li>{@link com.oakebase.platform.api.security.PrincipalResolver} — the module
 *       that owns a population of users turns an id into grants. A new realm — the storefront, a
 *       supplier portal — is one implementation, in that module, changing nothing here.</li>
 * </ul>
 *
 * <p>Each has exactly one implementation today. That is deliberate: they exist because
 * {@code identity} cannot import {@code inventory} or {@code ecom} without creating the cycle the
 * boundary test forbids, not because a framework might one day be useful.
 *
 * <p>See {@code docs/plans/02-identity.md}.
 */
package com.oakebase.platform.api.security;
