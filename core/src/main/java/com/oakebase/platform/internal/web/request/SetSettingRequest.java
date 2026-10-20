package com.oakebase.platform.internal.web.request;

import com.oakebase.platform.api.security.ScopeType;
import jakarta.validation.constraints.NotNull;

import java.util.UUID;

/**
 * Set a setting at one place. {@code value} is the plain JSON the setting's type expects - {@code true}, {@code 7},
 * {@code "SATURDAY"}, {@code ["FRIDAY"]}, or a decimal as a string - and is checked against the setting's definition.
 */
public record SetSettingRequest(@NotNull ScopeType scopeType, @NotNull UUID scopeId, @NotNull Object value) {
}
