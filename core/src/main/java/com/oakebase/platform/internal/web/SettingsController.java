package com.oakebase.platform.internal.web;

import com.oakebase.platform.api.error.CommonError;
import com.oakebase.platform.api.error.DomainException;
import com.oakebase.platform.api.security.ScopeRef;
import com.oakebase.platform.api.security.ScopeType;
import com.oakebase.platform.api.web.ETag;
import com.oakebase.platform.internal.service.SettingsService;
import com.oakebase.platform.internal.web.request.SetSettingRequest;
import com.oakebase.platform.internal.web.view.SettingView;
import io.swagger.v3.oas.annotations.Parameter;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * HTTP for configuring an organization (core plan 42). Every call names the organization; the place defaults to the
 * organization itself. Conventions as the other master-data controllers: {@code If-Match} on every change, the version
 * in the {@code ETag}, 404 for anything the caller cannot see.
 */
@RestController
@RequestMapping("/api/v1/settings")
class SettingsController {

    private final SettingsService settings;

    SettingsController(SettingsService settings) {
        this.settings = settings;
    }

    /** The settings the caller may see at a place, with their effective values. {@code scopeType} and {@code scopeId} go together. */
    @GetMapping
    List<SettingView> list(@RequestParam UUID organizationId,
                           @RequestParam(required = false) ScopeType scopeType,
                           @RequestParam(required = false) UUID scopeId,
                           @RequestParam(required = false) String group) {
        return settings.list(organizationId, scopeOf(scopeType, scopeId), group).stream().map(SettingView::of).toList();
    }

    @PutMapping("/{key}")
    ResponseEntity<SettingView> set(@PathVariable String key, @RequestParam UUID organizationId,
                                    @Parameter(required = true) @RequestHeader(value = HttpHeaders.IF_MATCH, required = false)
                                    String ifMatch,
                                    @Valid @RequestBody SetSettingRequest request) {
        SettingView view = SettingView.of(settings.set(organizationId, key,
                new ScopeRef(request.scopeType(), request.scopeId()), ETag.require(ifMatch), request.value()));
        return ResponseEntity.ok().eTag(ETag.of(view.version())).body(view);
    }

    /** Reverts to the inherited value. Nothing stored at the place is not an error. */
    @DeleteMapping("/{key}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    ResponseEntity<Void> remove(@PathVariable String key, @RequestParam UUID organizationId,
                                @RequestParam ScopeType scopeType, @RequestParam UUID scopeId,
                                @Parameter(required = true) @RequestHeader(value = HttpHeaders.IF_MATCH, required = false)
                                String ifMatch) {
        settings.remove(organizationId, key, new ScopeRef(scopeType, scopeId), ETag.require(ifMatch));
        return ResponseEntity.noContent().build();
    }

    private static ScopeRef scopeOf(ScopeType type, UUID id) {
        if ((type == null) != (id == null)) {
            throw new DomainException(CommonError.VALIDATION_FAILED, "scopeType and scopeId go together.");
        }
        return type == null ? null : new ScopeRef(type, id);
    }
}
