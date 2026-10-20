package com.oakebase.platform.internal.service;

import com.oakebase.platform.api.audit.AuditLog;
import com.oakebase.platform.api.error.CommonError;
import com.oakebase.platform.api.error.DomainException;
import com.oakebase.platform.api.security.AuthorizationService;
import com.oakebase.platform.api.security.ScopeRef;
import com.oakebase.platform.api.settings.ChangeAuthority;
import com.oakebase.platform.api.settings.SettingDefinition;
import com.oakebase.platform.internal.settings.SettingScopes;
import com.oakebase.platform.internal.settings.SettingValueStore;
import com.oakebase.platform.internal.settings.SettingsRegistry;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * The transaction boundary for configuring an organization (core plan 42): list what it may configure, set a value at
 * a place, revert to inherited.
 *
 * <p><strong>Organization first.</strong> Every operation names an organization and a place; the place must exist and
 * belong to that organization. Two organizations therefore hold independent values of the same key, and neither can
 * read or change the other's.
 *
 * <p><strong>One refusal for everything the caller may not see (rule 16):</strong> an unknown key, an unknown place, a
 * place of another organization, a setting the caller holds no read permission for, and a list with nothing readable all
 * answer the identical 404 with the identical message - no refusal reveals which of those it was, so ids and keys cannot
 * be probed.
 *
 * <p><strong>Permission AND scope (rule 12):</strong> seeing a setting needs its read permission at the place, changing
 * it needs its manage permission at the place - or at the place's container for a setting that loosens a control
 * ({@link ChangeAuthority#AT_CONTAINER}, rule 21). Each setting names the permissions of the module that owns it, so
 * the person who may change the close policy is the person who may close.
 *
 * <p><strong>Optimistic locking:</strong> the version a client sees is the row's (an opaque number, never reused), "no
 * row" is 0, and a change must quote it ({@code If-Match}); two administrators saving the same setting cannot both win,
 * and a quote taken before a revert cannot overwrite the value saved after it. Saving the value already stored changes
 * nothing and is not audited. Every real change is audited with before and after.
 */
@Service
@Transactional(readOnly = true)
public class SettingsService {

    /** Where an effective value came from: {@code DEFAULT}, or the kind of place that set it. */
    public record Source(String kind, @Nullable UUID scopeId) {
    }

    /**
     * One setting as the caller sees it at one place.
     *
     * @param value      the effective value, JSON form
     * @param version    the version of the row stored exactly at this place (0 = none) - what {@code If-Match} must quote
     * @param manageable whether the caller may change it here
     */
    public record Item(SettingDefinition<?> definition, Object value, Source source, long version, boolean manageable) {
    }

    private final SettingsRegistry registry;
    private final SettingScopes scopes;
    private final SettingValueStore store;
    private final AuthorizationService authorization;
    private final AuditLog audit;

    SettingsService(SettingsRegistry registry, SettingScopes scopes, SettingValueStore store,
                    AuthorizationService authorization, AuditLog audit) {
        this.registry = registry;
        this.scopes = scopes;
        this.store = store;
        this.authorization = authorization;
        this.audit = audit;
    }

    /**
     * The settings the caller may see at {@code scope} (default: the organization), with their effective values.
     * Settings the caller may not read are simply absent, like any other list.
     */
    public List<Item> list(UUID organizationId, @Nullable ScopeRef scope, @Nullable String group) {
        ScopeRef place = scope == null ? ScopeRef.organization(organizationId) : scope;
        SettingScopes.Chain chain = requireChain(organizationId, place);
        boolean superAdmin = authorization.current().superAdmin();
        Set<String> atPlace = superAdmin ? Set.of() : authorization.permissionCodesAt(chain.place());
        Set<String> atContainer = superAdmin ? Set.of() : authorization.permissionCodesAt(chain.container());
        List<SettingValueStore.Row> rows = store.forPlaces(organizationId, chain.scopes());

        List<Item> items = new ArrayList<>();
        int readable = 0;
        for (SettingDefinition<?> definition : registry.all()) {
            if (!superAdmin && !atPlace.contains(definition.readPermission().code())) {
                continue;
            }
            readable++;
            if (group != null && !group.equals(definition.group())) {
                continue;
            }
            Set<String> manageHeldAt = definition.authority() == ChangeAuthority.AT_CONTAINER ? atContainer : atPlace;
            boolean manageable = definition.scopes().contains(chain.place().type())
                    && (superAdmin || manageHeldAt.contains(definition.managePermission().code()));
            items.add(describe(definition, chain, rows, manageable));
        }
        if (readable == 0) {
            // Nothing here is the caller's to see - answered exactly as a place that does not exist is (rule 16).
            throw notFound();
        }
        return items;
    }

    /**
     * @param expectedVersion what the caller's {@code If-Match} named; 0 when nothing is stored at this place yet
     * @param rawValue        the JSON value, already parsed (boolean, number, string, list)
     */
    @Transactional
    public Item set(UUID organizationId, String key, ScopeRef scope, long expectedVersion, Object rawValue) {
        SettingDefinition<?> definition = requireDefinition(key);
        SettingScopes.Chain chain = requireChain(organizationId, scope);
        requireReadable(definition, scope);
        if (!definition.scopes().contains(scope.type())) {
            throw new DomainException(CommonError.SETTING_SCOPE_NOT_ALLOWED,
                    key + " cannot be set at " + scope.type() + ". It can be set at: " + definition.scopes() + ".");
        }
        authorization.require(definition.managePermission(), manageScope(definition, chain));
        Object value = normalise(definition, rawValue);

        UUID actor = authorization.current().id();
        var existing = store.find(organizationId, key, scope);
        long current = existing.map(SettingValueStore.Row::version).orElse(0L);
        if (expectedVersion != current) {
            throw staleVersion(key, current, expectedVersion);
        }
        if (existing.isPresent() && existing.get().value().equals(value)) {
            // Saving what is already stored: no new version, no audit row, nothing to undo.
            return describe(definition, chain, store.forPlaces(organizationId, chain.scopes()), true);
        }
        if (existing.isPresent()) {
            if (!store.update(existing.get().id(), value, expectedVersion, actor)) {
                throw staleVersion(key, current + 1, expectedVersion);
            }
        } else if (!store.insert(organizationId, key, scope, value, actor)) {
            throw staleVersion(key, 1, expectedVersion);
        }

        UUID rowId = store.find(organizationId, key, scope).orElseThrow().id();
        Map<String, Object> detail = auditDetail(organizationId, key, scope);
        detail.put("from", existing.map(row -> row.value().toString()).orElse(null));
        detail.put("to", value.toString());
        audit.record("PLATFORM.SETTING_CHANGED", "SETTING", rowId, detail);
        return describe(definition, chain, store.forPlaces(organizationId, chain.scopes()), true);
    }

    /** Reverts to inherited: removes the value stored at exactly this place. Removing nothing is not an error. */
    @Transactional
    public void remove(UUID organizationId, String key, ScopeRef scope, long expectedVersion) {
        SettingDefinition<?> definition = requireDefinition(key);
        SettingScopes.Chain chain = requireChain(organizationId, scope);
        requireReadable(definition, scope);
        authorization.require(definition.managePermission(), manageScope(definition, chain));

        var existing = store.find(organizationId, key, scope);
        long current = existing.map(SettingValueStore.Row::version).orElse(0L);
        if (expectedVersion != current) {
            throw staleVersion(key, current, expectedVersion);
        }
        if (existing.isEmpty()) {
            return;
        }
        if (!store.delete(existing.get().id(), expectedVersion)) {
            throw staleVersion(key, current + 1, expectedVersion);
        }
        Map<String, Object> detail = auditDetail(organizationId, key, scope);
        detail.put("from", existing.get().value().toString());
        audit.record("PLATFORM.SETTING_REVERTED", "SETTING", existing.get().id(), detail);
    }

    // ---------------------------------------------------------------- helpers

    private Item describe(SettingDefinition<?> definition, SettingScopes.Chain chain,
                          List<SettingValueStore.Row> placeRows, boolean manageable) {
        Object value = definition.defaultJson();
        Source source = new Source("DEFAULT", null);
        long version = 0;
        for (SettingValueStore.Row row : placeRows) {
            if (row.key().equals(definition.key()) && row.scope().equals(chain.place())) {
                version = row.version();
            }
        }
        search:
        for (ScopeRef place : chain.scopes()) {
            for (SettingValueStore.Row row : placeRows) {
                if (row.key().equals(definition.key()) && row.scope().equals(place)) {
                    try {
                        value = normalise(definition, row.value());
                        source = new Source(place.type().name(), place.id());
                        break search;
                    } catch (DomainException e) {
                        // A stored value the definition no longer accepts is skipped, as SettingsResolver skips it:
                        // the next place up supplies the value, never straight to the default.
                    }
                }
            }
        }
        return new Item(definition, value, source, version, manageable);
    }

    private SettingDefinition<?> requireDefinition(String key) {
        return registry.find(key).orElseThrow(SettingsService::notFound);
    }

    private SettingScopes.Chain requireChain(UUID organizationId, ScopeRef scope) {
        return scopes.verifiedChain(organizationId, scope).orElseThrow(SettingsService::notFound);
    }

    /** A setting the caller may not read is "no such setting" (rule 16) - the same answer as every other refusal here. */
    private void requireReadable(SettingDefinition<?> definition, ScopeRef scope) {
        boolean readable = authorization.current().superAdmin()
                || authorization.permissionCodesAt(scope).contains(definition.readPermission().code());
        if (!readable) {
            throw notFound();
        }
    }

    /** The one refusal: same status, code and message whether the key, the place, the organization or the permission is the problem. */
    private static DomainException notFound() {
        return new DomainException(CommonError.SETTING_NOT_FOUND, "No such setting here.");
    }

    private static ScopeRef manageScope(SettingDefinition<?> definition, SettingScopes.Chain chain) {
        return definition.authority() == ChangeAuthority.AT_CONTAINER ? chain.container() : chain.place();
    }

    /** Validates and returns the JSON form, so what is stored is always the normalised value. */
    private static <T> Object normalise(SettingDefinition<T> definition, Object raw) {
        try {
            return definition.type().toJson(definition.parse(raw));
        } catch (IllegalArgumentException e) {
            throw new DomainException(CommonError.SETTING_VALUE_INVALID, definition.key() + ": " + e.getMessage());
        }
    }

    private static Map<String, Object> auditDetail(UUID organizationId, String key, ScopeRef scope) {
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("organizationId", organizationId.toString());
        detail.put("key", key);
        detail.put("scopeType", scope.type().name());
        detail.put("scopeId", scope.id().toString());
        return detail;
    }

    private static DomainException staleVersion(String key, long actual, long expected) {
        return new DomainException(CommonError.VERSION_CONFLICT,
                "The setting " + key + " is at version " + actual + "; the request was built from version " + expected
                        + ". Fetch it again and reapply the change.");
    }
}
