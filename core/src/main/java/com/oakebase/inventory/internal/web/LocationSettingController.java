package com.oakebase.inventory.internal.web;

import com.oakebase.inventory.api.view.LocationSettingView;
import com.oakebase.inventory.internal.service.LocationSettingService;
import com.oakebase.inventory.internal.web.request.UpdateLocationSettingRequest;
import com.oakebase.platform.api.web.ETag;
import io.swagger.v3.oas.annotations.Parameter;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/** HTTP for what inventory decides per location (core plan 25). Conventions as the other master-data controllers. */
@RestController
@RequestMapping("/api/v1/inventory/locations/{locationId}/settings")
class LocationSettingController {

    private final LocationSettingService settings;

    LocationSettingController(LocationSettingService settings) {
        this.settings = settings;
    }

    @GetMapping
    ResponseEntity<LocationSettingView> get(@PathVariable UUID locationId) {
        return withETag(settings.get(locationId));
    }

    @PutMapping
    ResponseEntity<LocationSettingView> update(
            @PathVariable UUID locationId,
            @Parameter(required = true) @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) String ifMatch,
            @Valid @RequestBody UpdateLocationSettingRequest request) {
        return withETag(settings.update(locationId, ETag.require(ifMatch), request.allowNegativeStock()));
    }

    private static ResponseEntity<LocationSettingView> withETag(LocationSettingView view) {
        return ResponseEntity.ok().eTag(ETag.of(view.version())).body(view);
    }
}
