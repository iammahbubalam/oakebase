package com.oakebase.platform.internal.settings;

import com.oakebase.platform.api.settings.SettingDefinition;
import com.oakebase.platform.api.settings.SettingsCatalog;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

/**
 * Every setting any module declared (core plan 42), collected from the {@link SettingsCatalog} beans.
 *
 * <p>Refuses to start when two modules claim one key: a key is stored, so a silent winner would make one module read
 * the other's value. Same stance as {@code AuthorizationServiceImpl} takes for a scope type claimed twice.
 */
@Component
public class SettingsRegistry {

    private final Map<String, SettingDefinition<?>> byKey = new TreeMap<>();

    SettingsRegistry(List<SettingsCatalog> catalogs) {
        for (SettingsCatalog catalog : catalogs) {
            for (SettingDefinition<?> definition : catalog.settings()) {
                SettingDefinition<?> clash = byKey.put(definition.key(), definition);
                if (clash != null) {
                    throw new IllegalStateException("two settings claim the key " + definition.key()
                            + " (declared by " + clash.module() + " and " + definition.module() + ")");
                }
            }
        }
    }

    public Optional<SettingDefinition<?>> find(String key) {
        return Optional.ofNullable(byKey.get(key));
    }

    /** All definitions, ordered by key. */
    public Collection<SettingDefinition<?>> all() {
        return List.copyOf(byKey.values());
    }
}
