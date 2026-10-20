package com.oakebase.platform.settings;

import com.oakebase.platform.api.settings.SettingDefinition;
import com.oakebase.platform.internal.settings.SettingsRegistry;
import com.oakebase.support.AbstractIntegrationTest;
import com.oakebase.support.DeclaredSettings;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("settings are registered")
class SettingsRegistrationIT extends AbstractIntegrationTest {

    @Autowired
    private SettingsRegistry registry;

    @Test
    @DisplayName("every setting a module declares as a constant is offered through a SettingsCatalog - none is forgotten")
    void everyDeclaredSettingIsRegistered() {
        assertThat(DeclaredSettings.all().stream().map(d -> d.definition().key()))
                .as("a constant nobody put in a catalog would be unusable: the API would answer 404 for it")
                .isNotEmpty().allSatisfy(key -> assertThat(registry.find(key)).as(key).isPresent());
        assertThat(registry.all()).extracting(SettingDefinition::key)
                .contains(TestSettings.ANYWHERE.key(), TestSettings.ABOVE_THE_PLACE.key());
    }
}
