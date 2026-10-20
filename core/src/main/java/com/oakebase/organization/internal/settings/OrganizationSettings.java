package com.oakebase.organization.internal.settings;

import com.oakebase.organization.internal.permission.OrganizationPermission;
import com.oakebase.platform.api.security.ScopeType;
import com.oakebase.platform.api.settings.SettingDefinition;
import com.oakebase.platform.api.settings.SettingType;

import java.time.LocalTime;
import java.util.List;

/**
 * What an organization may configure about how its business calendar runs (core plan 42). Each business sets its own:
 * one company's week starts on Saturday and ends on Friday, another's on Sunday.
 *
 * <p>These are declared here, next to the organization's permissions, because the module that owns the concept owns the
 * knobs; the platform stores, validates and audits the values per organization. Other modules - analytics periods,
 * schedules, close policies - read them through {@code Settings} and never learn where they are kept.
 */
public final class OrganizationSettings {

    private static final String[] DAYS = {"SATURDAY", "SUNDAY", "MONDAY", "TUESDAY", "WEDNESDAY", "THURSDAY", "FRIDAY"};

    public static final SettingDefinition<String> WEEK_STARTS_ON = SettingDefinition.of(
                    "organization.week.starts_on", SettingType.oneOf(DAYS), "SATURDAY")
            .group("Calendar").label("Week starts on")
            .help("The first day of a business week in reports, comparisons and schedules. Changing it changes how "
                    + "weekly figures are grouped from now on; documents already recorded are not touched.")
            .scopes(ScopeType.ORGANIZATION)
            .permissions(OrganizationPermission.READ, OrganizationPermission.MANAGE)
            .build();

    public static final SettingDefinition<List<String>> WEEKEND_DAYS = SettingDefinition.of(
                    "organization.week.weekend_days", SettingType.listOf(SettingType.oneOf(DAYS), 0, 3), List.of("FRIDAY"))
            .group("Calendar").label("Weekend days")
            .help("Days the business treats as its weekend. Business-day figures (average per working day, delivery "
                    + "lead time) skip them. Leave empty for a business that trades every day.")
            .scopes(ScopeType.ORGANIZATION)
            .permissions(OrganizationPermission.READ, OrganizationPermission.MANAGE)
            .build();

    public static final SettingDefinition<LocalTime> BUSINESS_DAY_STARTS_AT = SettingDefinition.of(
                    "organization.business_day.starts_at", SettingType.time(), LocalTime.MIDNIGHT)
            .group("Calendar").label("Business day starts at")
            .help("When a trading day begins. A business that sells until 2 a.m. sets 04:00 so late sales count toward the "
                    + "day they belong to. \"Today\" in every report follows this.")
            .scopes(ScopeType.ORGANIZATION)
            .permissions(OrganizationPermission.READ, OrganizationPermission.MANAGE)
            .build();

    private OrganizationSettings() {
    }
}
