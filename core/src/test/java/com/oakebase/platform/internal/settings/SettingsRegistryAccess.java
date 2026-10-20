package com.oakebase.platform.internal.settings;

import com.oakebase.platform.api.settings.SettingsCatalog;

import java.util.List;

/** Test-only door to the package-private constructor, so the registry's start-up rule can be tested without Spring. */
public final class SettingsRegistryAccess {

    private SettingsRegistryAccess() {
    }

    public static SettingsRegistry of(List<SettingsCatalog> catalogs) {
        return new SettingsRegistry(catalogs);
    }
}
