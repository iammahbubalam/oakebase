package com.oakebase.platform.api.security;

import java.util.Collection;

/**
 * A module's declaration of what it can do. One {@code @Bean} per module:
 *
 * <pre>{@code
 * @Bean
 * PermissionCatalog inventoryPermissions() {
 *     return () -> List.of(InventoryPermission.values());
 * }
 * }</pre>
 *
 * <p>{@code identity} collects every catalog on startup and stores the union, so an administrator
 * can be shown the list and a role can reference it. Collecting beans rather than importing enums
 * is what lets {@code identity} know the whole permission set without depending on a single
 * business module — the dependency would be a cycle, and the boundary test would fail the build.
 *
 * <p>Adding a module therefore costs one enum and one bean. Nothing in {@code identity} changes.
 */
@FunctionalInterface
public interface PermissionCatalog {

    Collection<? extends Permission> permissions();
}
