package com.oakebase.platform.internal.web.view;

import com.oakebase.platform.api.security.ScopeType;
import com.oakebase.platform.internal.service.SettingsService;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * One setting at one place: what it is, what it is now, where that value came from, and whether the caller may change
 * it. {@code version} is the version of the value stored exactly here (0 = nothing stored, the value is inherited) and
 * is what {@code If-Match} must quote when changing it.
 */
public record SettingView(String key, String group, String label, String help, String type,
                          Map<String, Object> constraints, Object defaultValue, List<ScopeType> scopes,
                          Object value, SettingSourceView source, long version, boolean manageable,
                          String readPermission, String managePermission, String authority) {

    /** {@code kind} is {@code DEFAULT} or the kind of place that set the value. */
    public record SettingSourceView(String kind, @Nullable UUID scopeId) {
    }

    public static SettingView of(SettingsService.Item item) {
        var definition = item.definition();
        return new SettingView(definition.key(), definition.group(), definition.label(), definition.help(),
                definition.type().name(), definition.type().describe(), definition.defaultJson(),
                definition.scopes().stream().sorted().toList(), item.value(),
                new SettingSourceView(item.source().kind(), item.source().scopeId()), item.version(),
                item.manageable(), definition.readPermission().code(), definition.managePermission().code(),
                definition.authority().name());
    }
}
