package com.oakebase.platform.settings;

import com.oakebase.platform.api.settings.SettingDefinition;
import com.oakebase.platform.api.settings.SettingType;
import com.oakebase.platform.api.settings.SettingsCatalog;
import com.oakebase.platform.internal.settings.SettingsRegistryAccess;
import com.oakebase.support.TestPermissions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("settings registry")
class SettingsRegistryTest {

    private static SettingDefinition<Boolean> setting(String key) {
        return SettingDefinition.of(key, SettingType.bool(), false).group("g").label("l").help("h")
                .permissions(TestPermissions.Code.ALPHA, TestPermissions.Code.BETA).build();
    }

    @Test
    @DisplayName("two modules claiming one key refuse to start - a silent winner would let one read the other's value")
    void duplicateKeyRefusesToStart() {
        SettingsCatalog first = () -> List.of(setting("testing.area.same"));
        SettingsCatalog second = () -> List.of(setting("testing.area.same"));

        assertThatThrownBy(() -> SettingsRegistryAccess.of(List.of(first, second)))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("testing.area.same");
    }

    @Test
    @DisplayName("every declared setting is found by key, and an unknown key is simply absent")
    void lookup() {
        var registry = SettingsRegistryAccess.of(List.of(() -> List.of(setting("testing.area.a"), setting("testing.area.b"))));

        assertThat(registry.find("testing.area.a")).isPresent();
        assertThat(registry.find("testing.area.nope")).isEmpty();
        assertThat(registry.all()).extracting(SettingDefinition::key).containsExactly("testing.area.a", "testing.area.b");
    }
}
