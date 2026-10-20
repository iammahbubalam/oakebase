package com.oakebase.platform.settings;

import com.oakebase.platform.api.security.ScopeType;
import com.oakebase.platform.api.settings.ChangeAuthority;
import com.oakebase.platform.api.settings.SettingDefinition;
import com.oakebase.platform.api.settings.SettingType;
import com.oakebase.platform.api.settings.SettingsCatalog;
import com.oakebase.support.TestPermissions;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.List;

/**
 * Settings only the tests know about, so the engine can be exercised where the real definitions are narrow: every
 * real calendar setting is organization-level, but inheritance (location over org unit over organization) and
 * "decided above the place" need settings that may be set lower down. Lives in test sources, so it reaches no
 * production build - the same arrangement as {@link TestPermissions}.
 */
@Component
public class TestSettings implements SettingsCatalog {

    /** May be set anywhere; whoever manages the place may change it. */
    public static final SettingDefinition<Integer> ANYWHERE = SettingDefinition.of(
                    "testing.thresholds.near_expiry_days", SettingType.integer(1, 90), 7)
            .group("Testing").label("Near-expiry days").help("A setting settable at every kind of place.")
            .scopes(ScopeType.ORGANIZATION, ScopeType.ORG_UNIT, ScopeType.LOCATION)
            .permissions(TestPermissions.Code.ALPHA, TestPermissions.Code.BETA)
            .build();

    /** May be set anywhere, but is decided at the container of the place (rule 21). */
    public static final SettingDefinition<Boolean> ABOVE_THE_PLACE = SettingDefinition.of(
                    "testing.controls.loosened", SettingType.bool(), false)
            .group("Testing").label("Loosened control").help("A setting that weakens a control at a place.")
            .scopes(ScopeType.ORGANIZATION, ScopeType.LOCATION)
            .permissions(TestPermissions.Code.ALPHA, TestPermissions.Code.BETA)
            .authority(ChangeAuthority.AT_CONTAINER)
            .build();

    @Override
    public Collection<SettingDefinition<?>> settings() {
        return List.of(ANYWHERE, ABOVE_THE_PLACE);
    }
}
