package com.oakebase.organization.api.view;

import org.jspecify.annotations.Nullable;
import com.oakebase.shared.Code;
import com.oakebase.shared.LifecycleStatus;

import java.time.ZoneId;
import java.util.UUID;

/**
 * An organization as seen from outside the module. A record, never the entity: exposing
 * {@code Organization} would hand callers its setters, its lazy proxies and its version.
 */
public record OrganizationView(
        UUID id,
        Code code,
        String name,
        @Nullable String legalName,
        @Nullable String bin,
        String baseCurrency,
        short fiscalYearStartMonth,
        ZoneId timezone,
        LifecycleStatus status,
        long version) {
}
