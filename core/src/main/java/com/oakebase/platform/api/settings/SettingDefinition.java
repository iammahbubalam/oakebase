package com.oakebase.platform.api.settings;

import com.oakebase.platform.api.security.Permission;
import com.oakebase.platform.api.security.ScopeType;

import java.util.EnumSet;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * One thing a business may configure without a code change (core plan 42, "configured, not modified").
 *
 * <p>Declared by the module that reads it, as a constant next to its permissions, and offered to the platform through
 * a {@link SettingsCatalog}. The platform stores, validates, audits and resolves it per organization; the module only
 * asks {@link Settings#get}. Invariants and security rules are never settings - a setting changes a choice, never a rule.
 *
 * <pre>{@code
 * public static final SettingDefinition<String> WEEK_STARTS_ON = SettingDefinition.of(
 *         "organization.week.starts_on", SettingType.oneOf("SATURDAY", "SUNDAY", "MONDAY"), "SATURDAY")
 *     .label("Week starts on").help("The first day of a business week in reports and schedules.")
 *     .group("Calendar").scopes(ScopeType.ORGANIZATION)
 *     .permissions(OrganizationPermission.READ, OrganizationPermission.MANAGE)
 *     .build();
 * }</pre>
 *
 * @param key              {@code module.area.name} in lower snake case; stable forever (it is stored)
 * @param type             the value's kind and constraints
 * @param defaultValue     what everyone reads until someone changes it; must satisfy {@code type}
 * @param scopes           where it may be set; reading at a narrower scope inherits from the nearest one that sets it
 * @param group            screen grouping ("Calendar", "Closing")
 * @param label            one line, shown as the field name
 * @param help             what changes when this changes, in plain words
 * @param readPermission   needed, at the scope read, to see the value over HTTP (modules read it internally freely)
 * @param managePermission needed to change it
 * @param authority        where {@code managePermission} is checked - at the scope itself, or at its container
 * @param <T>              the Java type the module reads
 */
public record SettingDefinition<T>(String key, SettingType<T> type, T defaultValue, Set<ScopeType> scopes,
                                   String group, String label, String help,
                                   Permission readPermission, Permission managePermission, ChangeAuthority authority) {

    private static final Pattern KEY = Pattern.compile("^[a-z][a-z0-9_]*(\\.[a-z][a-z0-9_]*){2,4}$");

    public SettingDefinition {
        Objects.requireNonNull(key, "key");
        if (key.length() > 100 || !KEY.matcher(key).matches()) {
            throw new IllegalArgumentException("setting key " + key + " must be module.area.name in lower snake case, at most 100 characters");
        }
        Objects.requireNonNull(type, key + ": type");
        Objects.requireNonNull(defaultValue, key + ": default");
        try {
            // The default must pass the same check a write does, or the setting is born broken.
            type.fromJson(type.toJson(defaultValue));
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException(key + ": the default " + e.getMessage(), e);
        }
        if (scopes == null || scopes.isEmpty()) {
            throw new IllegalArgumentException(key + ": at least one scope");
        }
        scopes = Set.copyOf(scopes);
        requireText(group, key, "group");
        requireText(label, key, "label");
        requireText(help, key, "help");
        Objects.requireNonNull(readPermission, key + ": read permission");
        Objects.requireNonNull(managePermission, key + ": manage permission");
        Objects.requireNonNull(authority, key + ": authority");
    }

    /** The module that declared it - the first segment of the key. */
    public String module() {
        return key.substring(0, key.indexOf('.'));
    }

    /** Validates a raw JSON value and returns it typed. */
    public T parse(Object raw) {
        if (raw == null) {
            throw new IllegalArgumentException("a value is required (remove the setting to inherit instead)");
        }
        return type.fromJson(raw);
    }

    /** The JSON form of the default, for the catalog. */
    public Object defaultJson() {
        return type.toJson(defaultValue);
    }

    public static <T> Builder<T> of(String key, SettingType<T> type, T defaultValue) {
        return new Builder<>(key, type, defaultValue);
    }

    private static void requireText(String value, String key, String what) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(key + ": " + what + " is required");
        }
    }

    /** A fluent way to declare one, so a definition reads like a sentence. */
    public static final class Builder<T> {
        private final String key;
        private final SettingType<T> type;
        private final T defaultValue;
        private Set<ScopeType> scopes = EnumSet.of(ScopeType.ORGANIZATION);
        private String group;
        private String label;
        private String help;
        private Permission read;
        private Permission manage;
        private ChangeAuthority authority = ChangeAuthority.AT_SCOPE;

        private Builder(String key, SettingType<T> type, T defaultValue) {
            this.key = key;
            this.type = type;
            this.defaultValue = defaultValue;
        }

        public Builder<T> scopes(ScopeType first, ScopeType... rest) {
            this.scopes = EnumSet.of(first, rest);
            return this;
        }

        public Builder<T> group(String group) {
            this.group = group;
            return this;
        }

        public Builder<T> label(String label) {
            this.label = label;
            return this;
        }

        public Builder<T> help(String help) {
            this.help = help;
            return this;
        }

        public Builder<T> permissions(Permission read, Permission manage) {
            this.read = read;
            this.manage = manage;
            return this;
        }

        public Builder<T> authority(ChangeAuthority authority) {
            this.authority = authority;
            return this;
        }

        public SettingDefinition<T> build() {
            return new SettingDefinition<>(key, type, defaultValue, scopes, group, label, help, read, manage, authority);
        }
    }
}
