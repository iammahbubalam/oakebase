package com.oakebase.inventory.internal.service;

import com.oakebase.inventory.api.view.LocationSettingView;
import com.oakebase.inventory.internal.domain.LocationSetting;
import com.oakebase.inventory.internal.permission.InventoryPermission;
import com.oakebase.inventory.internal.persistence.LocationSettingRepository;
import com.oakebase.organization.api.query.LocationQuery;
import com.oakebase.organization.api.view.LocationView;
import com.oakebase.platform.api.audit.AuditLog;
import com.oakebase.platform.api.error.CommonError;
import com.oakebase.platform.api.error.DomainException;
import com.oakebase.platform.api.security.AuthorizationService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * The transaction boundary for what inventory decides per location (core plan 25) - today only whether a
 * location may be driven below zero.
 *
 * <p><strong>Reading</strong> needs {@code INVENTORY.READ} at the location. <strong>Changing</strong> needs
 * {@code INVENTORY.SETTINGS_MANAGE} at the location's <em>container</em>, not at the location (rule 21): a setting
 * that weakens stock control is exactly what a store's own manager must not be able to give themselves.
 *
 * <p>A location nobody configured has no row and reads as the defaults at version 0. The first save creates the
 * row (version 1 as the client sees it), so the {@code If-Match} protocol works from the very first call; two
 * people saving first settings at once cannot both win.
 */
@Service
@Transactional(readOnly = true)
public class LocationSettingService {

    private final LocationSettingRepository settings;
    private final InventoryService inventory;
    private final AuthorizationService authorization;
    private final AuditLog audit;
    private final LocationQuery locations;

    LocationSettingService(LocationSettingRepository settings, InventoryService inventory,
                           AuthorizationService authorization, AuditLog audit, LocationQuery locations) {
        this.locations = locations;
        this.settings = settings;
        this.inventory = inventory;
        this.authorization = authorization;
        this.audit = audit;
    }

    public LocationSettingView get(UUID locationId) {
        inventory.requireLocationReadable(locationId);
        return settings.findById(locationId).map(LocationSettingService::toView)
                .orElse(new LocationSettingView(locationId, false, 0));
    }

    /**
     * @param expectedVersion the version the caller's {@code If-Match} named, compared inside this transaction
     */
    @Transactional
    public LocationSettingView update(UUID locationId, long expectedVersion, boolean allowNegativeStock) {
        LocationView location = inventory.requireLocationReadable(locationId);
        authorization.require(InventoryPermission.SETTINGS_MANAGE, location.container());

        Optional<LocationSetting> existing = settings.findById(locationId);
        long current = existing.map(row -> row.getVersion() + 1).orElse(0L);
        if (expectedVersion != current) {
            throw staleVersion(current, expectedVersion);
        }

        boolean before = existing.map(LocationSetting::isAllowNegativeStock).orElse(false);
        requireAuthorityToLoosen(location, before, allowNegativeStock);
        LocationSettingView result;
        if (existing.isPresent()) {
            LocationSetting row = existing.get();
            row.change(allowNegativeStock);
            settings.saveAndFlush(row);
            result = toView(row);
        } else {
            if (settings.insertIfAbsent(locationId, allowNegativeStock) == 0) {
                throw staleVersion(1, expectedVersion);
            }
            result = new LocationSettingView(locationId, allowNegativeStock, 1);
        }

        if (before != allowNegativeStock) {
            Map<String, Object> detail = new LinkedHashMap<>();
            detail.put("from", before);
            detail.put("to", allowNegativeStock);
            detail.put("location", location.code().value());
            audit.record("INVENTORY.LOCATION_SETTING_CHANGED", "LOCATION", locationId, detail);
        }
        return result;
    }

    /**
     * Switching negative stock on is looser than the location's parent allows, unless the parent already permits
     * it: then it is the parent's container that decides, not the parent's own manager - or the manager of a
     * store could enable it for himself through a back room (rules 18 and 21).
     */
    private void requireAuthorityToLoosen(LocationView location, boolean before, boolean after) {
        UUID parentId = location.parentLocationId();
        if (before || !after || parentId == null) {
            return;
        }
        boolean parentAllows = settings.findAllowNegativeStockByLocationId(parentId).orElse(false);
        if (!parentAllows) {
            locations.findById(parentId).ifPresent(parent ->
                    authorization.require(InventoryPermission.SETTINGS_MANAGE, parent.container()));
        }
    }

    private static DomainException staleVersion(long actual, long expected) {
        return new DomainException(CommonError.VERSION_CONFLICT,
                "the setting is at version " + actual + "; the request was built from version " + expected
                        + ". Fetch it again and reapply the change.");
    }

    private static LocationSettingView toView(LocationSetting row) {
        return new LocationSettingView(row.getLocationId(), row.isAllowNegativeStock(), row.getVersion() + 1);
    }
}
