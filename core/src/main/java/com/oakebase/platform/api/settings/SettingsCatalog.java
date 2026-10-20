package com.oakebase.platform.api.settings;

import java.util.Collection;

/**
 * A module's declaration of what a business may configure - one bean per module, exactly like
 * {@link com.oakebase.platform.api.security.PermissionCatalog}:
 *
 * <pre>{@code
 * @Component
 * class OrganizationSettingsCatalog implements SettingsCatalog {
 *     public Collection<SettingDefinition<?>> settings() {
 *         return List.of(OrganizationSettings.WEEK_STARTS_ON);
 *     }
 * }
 * }</pre>
 *
 * <p>The platform collects every catalog at start-up and refuses to start if two modules claim one key. Adding a
 * setting therefore costs one constant and one line here; the API and the generated
 * {@code docs/core/api/settings-catalog.md} pick it up without further work.
 */
@FunctionalInterface
public interface SettingsCatalog {
    Collection<SettingDefinition<?>> settings();
}
