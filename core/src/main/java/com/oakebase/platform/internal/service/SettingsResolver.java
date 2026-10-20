package com.oakebase.platform.internal.service;

import com.oakebase.platform.api.security.ScopeRef;
import com.oakebase.platform.api.settings.SettingDefinition;
import com.oakebase.platform.api.settings.Settings;
import com.oakebase.platform.internal.settings.SettingScopes;
import com.oakebase.platform.internal.settings.SettingValueStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;

/**
 * The read side of the settings engine (core plan 42): one hierarchy lookup and one query per read, most specific wins.
 *
 * <p>Reads for one organization can never see another's values: the organization comes from the place asked about, and
 * the query names it.
 */
@Service
@Transactional(readOnly = true)
public class SettingsResolver implements Settings {

    private static final Logger log = LoggerFactory.getLogger(SettingsResolver.class);

    private final SettingScopes scopes;
    private final SettingValueStore store;

    SettingsResolver(SettingScopes scopes, SettingValueStore store) {
        this.scopes = scopes;
        this.store = store;
    }

    @Override
    public <T> T get(SettingDefinition<T> definition, ScopeRef scope) {
        Optional<SettingScopes.Chain> chain = scopes.chainOf(scope);
        if (chain.isEmpty()) {
            return definition.defaultValue();
        }
        List<SettingValueStore.Row> rows = store.forKeyAt(chain.get().organizationId(), definition.key(), chain.get().scopes());
        for (ScopeRef place : chain.get().scopes()) {
            for (SettingValueStore.Row row : rows) {
                if (row.scope().equals(place)) {
                    try {
                        return definition.parse(row.value());
                    } catch (IllegalArgumentException e) {
                        // The definition tightened after this value was saved. Reading must not fail, and it must not jump
                        // to the default either (which may be looser than what the organization configured above): carry
                        // on to the next place up the chain. The catalog test flags such a value for repair.
                        log.warn("setting {} at {} holds {} which no longer fits its definition ({}); using the next place up",
                                definition.key(), place, row.value(), e.getMessage());
                    }
                }
            }
        }
        return definition.defaultValue();
    }
}
