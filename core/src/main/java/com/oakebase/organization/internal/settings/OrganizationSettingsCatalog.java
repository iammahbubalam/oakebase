package com.oakebase.organization.internal.settings;

import com.oakebase.platform.api.settings.SettingDefinition;
import com.oakebase.platform.api.settings.SettingsCatalog;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.List;

/** One constant, one line here - the whole cost of a module declaring a setting. */
@Component
class OrganizationSettingsCatalog implements SettingsCatalog {

    @Override
    public Collection<SettingDefinition<?>> settings() {
        return List.of(OrganizationSettings.WEEK_STARTS_ON, OrganizationSettings.WEEKEND_DAYS,
                OrganizationSettings.BUSINESS_DAY_STARTS_AT);
    }
}
