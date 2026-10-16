package com.oakebase.organization.internal.service;

import com.oakebase.organization.api.query.LocationReachQuery;
import com.oakebase.organization.api.view.LocationReach;
import com.oakebase.organization.api.view.LocationTypeView;
import com.oakebase.organization.internal.domain.LocationType;
import com.oakebase.organization.internal.permission.OrganizationPermission;
import com.oakebase.organization.internal.persistence.LocationRepository;
import com.oakebase.organization.internal.persistence.LocationTypeRepository;
import com.oakebase.organization.internal.persistence.OrganizationRepository;
import com.oakebase.organization.internal.service.command.CreateLocationTypeCommand;
import com.oakebase.organization.internal.service.command.UpdateLocationTypeCommand;
import com.oakebase.platform.api.audit.AuditLog;
import com.oakebase.platform.api.error.DomainException;
import com.oakebase.platform.api.idempotency.IdempotencyGuard;
import com.oakebase.platform.api.idempotency.IdempotentResult;
import com.oakebase.platform.api.security.AuthorizationService;
import com.oakebase.platform.api.security.CurrentUser;
import com.oakebase.platform.api.security.ScopeRef;
import com.oakebase.shared.Code;
import com.oakebase.shared.LifecycleStatus;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.oakebase.organization.internal.error.OrganizationError.LOCATION_TYPE_CODE_TAKEN;
import static com.oakebase.organization.internal.error.OrganizationError.LOCATION_TYPE_NOT_FOUND;
import static com.oakebase.organization.internal.error.OrganizationError.LOCATION_ORGANIZATION_INACTIVE;

/**
 * The transaction boundary for location types (core plan 25): the business's own words for kinds of
 * location, and the capabilities a new location of each kind starts with.
 *
 * <p>System types (no organization) are seeded, shared and read-only; a company adds and edits its own with
 * {@code LOCATION_TYPE_MANAGE}. A company's code may not repeat a system code, because both appear in the
 * same picker. Editing a type never changes locations that already exist - capabilities are copied onto a
 * location when it is created - so nothing here needs the organization lock.
 */
@Service
@Transactional(readOnly = true)
public class LocationTypeService {

    private final AuthorizationService authorization;
    private final AuditLog audit;
    private final LocationTypeRepository types;
    private final LocationRepository locations;
    private final OrganizationRepository organizations;
    private final LocationReachQuery reach;
    private final IdempotencyGuard idempotency;

    LocationTypeService(LocationTypeRepository types, LocationRepository locations,
                        OrganizationRepository organizations, LocationReachQuery reach,
                        AuthorizationService authorization, AuditLog audit, IdempotencyGuard idempotency) {
        this.types = types;
        this.locations = locations;
        this.organizations = organizations;
        this.reach = reach;
        this.authorization = authorization;
        this.audit = audit;
        this.idempotency = idempotency;
    }

    // ---------------------------------------------------------------- commands

    @Transactional
    public IdempotentResult<LocationTypeView> create(@Nullable String idempotencyKey,
                                                     CreateLocationTypeCommand command) {
        return idempotency.executeOptional("organization.locationType.create", idempotencyKey,
                authorization.current().id(), command, 201, LocationTypeView.class, () -> create(command));
    }

    @Transactional
    public LocationTypeView create(CreateLocationTypeCommand command) {
        authorization.require(OrganizationPermission.LOCATION_TYPE_MANAGE,
                ScopeRef.organization(command.organizationId()));
        if (!organizations.existsByIdAndStatus(command.organizationId(), LifecycleStatus.ACTIVE)) {
            throw DomainException.conflict(LOCATION_ORGANIZATION_INACTIVE,
                    "organization " + command.organizationId() + " does not exist or is archived",
                    Map.of("organizationId", command.organizationId().toString()));
        }
        requireCodeAvailable(command.organizationId(), command.code());

        LocationType type = types.saveAndFlush(LocationType.forCompany(command.organizationId(), command.code(),
                command.name(), command.capabilities()));
        audit.record("LOCATION_TYPE.CREATED", "LOCATION_TYPE", type.getId(), LocationService.detail(
                "code", type.getCode().value(), "name", type.getName(), "capabilities", sorted(type)));
        return toView(type);
    }

    @Transactional
    public LocationTypeView update(UUID id, long expectedVersion, UpdateLocationTypeCommand command) {
        LocationType type = requireVisible(id);
        type.requireVersion(expectedVersion);
        requireManage(type);
        String oldName = type.getName();
        String oldCapabilities = sorted(type);
        type.update(command.name(), command.capabilities());
        types.saveAndFlush(type);
        audit.record("LOCATION_TYPE.UPDATED", "LOCATION_TYPE", id, LocationService.detail(
                "fromName", oldName, "toName", type.getName(),
                "fromCapabilities", oldCapabilities, "toCapabilities", sorted(type)));
        return toView(type);
    }

    @Transactional
    public LocationTypeView archive(UUID id) {
        LocationType type = requireVisible(id);
        requireManage(type);
        type.archive();
        types.saveAndFlush(type);
        audit.record("LOCATION_TYPE.ARCHIVED", "LOCATION_TYPE", id, LocationService.detail("code", type.getCode().value()));
        return toView(type);
    }

    @Transactional
    public LocationTypeView activate(UUID id) {
        LocationType type = requireVisible(id);
        requireManage(type);
        type.activate();
        types.saveAndFlush(type);
        audit.record("LOCATION_TYPE.ACTIVATED", "LOCATION_TYPE", id, LocationService.detail("code", type.getCode().value()));
        return toView(type);
    }

    // ---------------------------------------------------------------- queries

    public LocationTypeView getById(UUID id) {
        return toView(requireVisible(id));
    }

    /**
     * The system types plus the organization's own, for a caller who can read locations of that
     * organization; anyone else gets an empty list (rule 16). Bounded by the domain.
     */
    public List<LocationTypeView> listFor(UUID organizationId) {
        if (!mayRead(organizationId)) {
            return List.of();
        }
        return types.findVisibleTo(organizationId).stream()
                .sorted(java.util.Comparator.comparing(LocationType::getCode))
                .map(LocationTypeService::toView)
                .toList();
    }

    // ---------------------------------------------------------------- helpers

    /** Whether the caller holds {@code LOCATION_READ} anywhere in the organization. */
    private boolean mayRead(UUID organizationId) {
        CurrentUser caller = authorization.current();
        if (caller.superAdmin()) {
            return true;
        }
        LocationReach scoped = reach.within(organizationId,
                caller.scopesHolding(List.of(OrganizationPermission.LOCATION_READ)));
        return !scoped.isEmpty();
    }

    /**
     * A system type is visible to anyone who can read locations anywhere; a company's own only to those who
     * can read locations of that company. Anything else is the same 404 as an unknown id.
     */
    private LocationType requireVisible(UUID id) {
        LocationType type = types.findWithCapabilities(id)
                .orElseThrow(() -> DomainException.notFound(LOCATION_TYPE_NOT_FOUND, "location type", id));
        boolean visible = type.isSystem()
                ? authorization.current().superAdmin()
                        || !authorization.current().scopesHolding(List.of(OrganizationPermission.LOCATION_READ)).isEmpty()
                : mayRead(type.getOrganizationId());
        if (!visible) {
            audit.record("SECURITY.PERMISSION_DENIED", "SCOPE", id,
                    Map.of("permission", OrganizationPermission.LOCATION_READ.code(), "scopeType", "LOCATION_TYPE",
                            "principal", authorization.current().id().toString()));
            throw DomainException.notFound(LOCATION_TYPE_NOT_FOUND, "location type", id);
        }
        return type;
    }

    /** System types fall through to the aggregate, which refuses them with LOCATION_TYPE.IS_SYSTEM. */
    private void requireManage(LocationType type) {
        if (!type.isSystem()) {
            authorization.require(OrganizationPermission.LOCATION_TYPE_MANAGE,
                    ScopeRef.organization(type.getOrganizationId()));
        }
    }

    private void requireCodeAvailable(UUID organizationId, Code code) {
        if (types.existsByOrganizationIdIsNullAndCode(code) || types.existsByOrganizationIdAndCode(organizationId, code)) {
            throw DomainException.conflict(LOCATION_TYPE_CODE_TAKEN,
                    "location type code " + code + " is already used", Map.of("code", code.value()));
        }
    }

    private static String sorted(LocationType type) {
        return type.getCapabilities().stream().map(Enum::name).sorted().toList().toString();
    }

    private static LocationTypeView toView(LocationType type) {
        return new LocationTypeView(type.getId(), type.getOrganizationId(), type.getCode(), type.getName(),
                type.getCapabilities(), type.getStatus(), type.getVersion());
    }
}
