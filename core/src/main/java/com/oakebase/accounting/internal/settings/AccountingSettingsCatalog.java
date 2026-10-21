package com.oakebase.accounting.internal.settings;

import com.oakebase.platform.api.settings.SettingDefinition;
import com.oakebase.platform.api.settings.SettingsCatalog;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.List;

/** One constant, one line here - the whole cost of a module declaring a setting. */
@Component
class AccountingSettingsCatalog implements SettingsCatalog {

    @Override
    public Collection<SettingDefinition<?>> settings() {
        return List.of(AccountingSettings.AGING_BUCKET_DAYS);
    }
}
