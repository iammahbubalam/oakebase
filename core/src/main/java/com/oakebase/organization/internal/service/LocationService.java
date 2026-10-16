package com.oakebase.organization.internal.service;

import com.oakebase.organization.api.query.LocationQuery;
import com.oakebase.organization.api.query.LocationReachQuery;
import com.oakebase.organization.api.type.LocationCapability;
import com.oakebase.organization.api.type.LocationUsage;
import com.oakebase.organization.api.view.LocationReach;
import com.oakebase.organization.api.view.LocationRef;
import com.oakebase.organization.api.view.LocationView;
import com.oakebase.organization.internal.domain.ContainerPolicy;
import com.oakebase.organization.internal.domain.Location;
import com.oakebase.organization.internal.domain.LocationType;
import com.oakebase.organization.internal.domain.OrgUnit;
import com.oakebase.organization.internal.permission.OrganizationPermission;
import com.oakebase.organization.internal.persistence.LocationRepository;
import com.oakebase.organization.internal.persistence.LocationTypeRepository;
import com.oakebase.organization.internal.persistence.OrgUnitRepository;
import com.oakebase.organization.internal.persistence.OrganizationRepository;
import com.oakebase.organization.internal.service.command.CreateLocationCommand;
import com.oakebase.organization.internal.service.command.UpdateLocationCommand;
import com.oakebase.platform.api.audit.AuditLog;
import com.oakebase.platform.api.error.DomainException;
import com.oakebase.platform.api.guard.LocationArchiveGuard;
import com.oakebase.platform.api.idempotency.IdempotencyGuard;
import com.oakebase.platform.api.idempotency.IdempotentResult;
import com.oakebase.platform.api.security.AuthorizationService;
import com.oakebase.platform.api.security.CurrentUser;
import com.oakebase.platform.api.security.ScopeRef;
import com.oakebase.platform.api.web.SearchText;
import com.oakebase.shared.Code;
import com.oakebase.shared.LifecycleStatus;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import static com.oakebase.organization.internal.error.OrganizationError.LOCATION_CODE_TAKEN;
import static com.oakebase.organization.internal.error.OrganizationError.LOCATION_HAS_ACTIVE_CHILDREN;
import static com.oakebase.organization.internal.error.OrganizationError.LOCATION_IN_USE;
import static com.oakebase.organization.internal.error.OrganizationError.LOCATION_IS_SYSTEM;
import static com.oakebase.organization.internal.error.OrganizationError.LOCATION_NOT_FOUND;
import static com.oakebase.organization.internal.error.OrganizationError.LOCATION_ONE_ORG_UNIT_CHOICE;
import static com.oakebase.organization.internal.error.OrganizationError.LOCATION_ORGANIZATION_INACTIVE;
import static com.oakebase.organization.internal.error.OrganizationError.LOCATION_PARENT_INACTIVE;
import static com.oakebase.organization.internal.error.OrganizationError.LOCATION_PARENT_LOOP;
import static com.oakebase.organization.internal.error.OrganizationError.LOCATION_TOO_DEEP;
import static com.oakebase.organization.internal.error.OrganizationError.LOCATION_TYPE_NOT_FOUND;
import static com.oakebase.organization.internal.error.OrganizationError.ORG_UNIT_INACTIVE;
import static com.oakebase.organization.internal.error.OrganizationError.ORG_UNIT_NOT_FOUND;

/**
 * The transaction boundary for locations (core plan 25), and the answer to "which locations does this set of
 * grants reach?" ({@link LocationReachQuery}) that every list in the system asks.
 *
 * <p><strong>Authority is over the container, not the location</strong> (rule 21, {@link ContainerPolicy}).
 * Name, address and contact details are the location's own manager's to edit. Creating, moving, retyping,
 * switching capabilities on and archiving need {@code LOCATION_MANAGE} at the location's container - its
 * parent location, else its org unit, else the organization - and, when it moves, at the destination
 * container too. Without that, a manager granted at one store could hide it from its regional manager by
 * moving it, or give it {@code SELL} for itself.
 *
 * <p>Every structure write takes the organization's advisory lock first, re-reads inside it, checks, writes,
 * flushes, and only then writes its audit entry - audit commits on its own, so recording before the flush
 * could leave a "moved" entry for a move a constraint refused. Cross-row rules live here because each needs
 * another row: the parent and org unit are in the same organization and active, no loop through the
 * location's descendants, and the tree stays within {@link Location#MAX_DEPTH}.
 */
@Service
@Transactional(readOnly = true)
public class LocationService implements LocationQuery, LocationReachQuery {

    /** An {@code IN ()} with nothing in it is invalid SQL; a list that matches nothing is this instead. */
    private static final UUID NOTHING = new UUID(0L, 0L);

    private final AuthorizationService authorization;
    private final AuditLog audit;
    private final LocationRepository locations;
    private final LocationTypeRepository types;
    private final OrgUnitRepository orgUnits;
    private final OrganizationRepository organizations;
    private final OrgUnitService orgUnitService;
    private final ObjectProvider<LocationArchiveGuard> archiveGuards;
    private final IdempotencyGuard idempotency;

    LocationService(LocationRepository locations, LocationTypeRepository types, OrgUnitRepository orgUnits,
                    OrganizationRepository organizations, OrgUnitService orgUnitService,
                    ObjectProvider<LocationArchiveGuard> archiveGuards,
                    AuthorizationService authorization, AuditLog audit, IdempotencyGuard idempotency) {
        this.locations = locations;
        this.types = types;
        this.orgUnits = orgUnits;
        this.organizations = organizations;
        this.orgUnitService = orgUnitService;
        this.archiveGuards = archiveGuards;
        this.authorization = authorization;
        this.audit = audit;
        this.idempotency = idempotency;
    }

    // ---------------------------------------------------------------- authorization

    /**
     * 404, not 403: a 403 would confirm the location exists, which is exactly the cross-location leak
     * rule 16 exists to prevent. The denial is audited because {@code has()} does not write the
     * {@code SECURITY.PERMISSION_DENIED} entry that {@code require()} would.
     */
    private void requireRead(UUID locationId) {
        if (!authorization.has(OrganizationPermission.LOCATION_READ, ScopeRef.location(locationId))) {
            audit.record("SECURITY.PERMISSION_DENIED", "SCOPE", locationId,
                    Map.of("permission", OrganizationPermission.LOCATION_READ.code(),
                            "scopeType", "LOCATION",
                            "principal", authorization.current().id().toString()));
            throw new DomainException(LOCATION_NOT_FOUND, "No location with id " + locationId + ".");
        }
    }

    /** {@code LOCATION_MANAGE} at the org unit itself; a no-op for "no unit". Unknown and forbidden units answer alike (403). */
    private void requireAuthorityOverUnit(UUID orgUnitId) {
        if (orgUnitId != null) {
            requireManageAt(ScopeRef.orgUnit(orgUnitId));
        }
    }

    private void requireManageAt(ScopeRef scope) {
        authorization.require(OrganizationPermission.LOCATION_MANAGE, scope);
    }

    private void lockStructure(UUID organizationId) {
        locations.lockStructure("org-structure:" + organizationId);
    }

    // ---------------------------------------------------------------- commands

    /**
     * {@link #create(CreateLocationCommand)} accepting an optional {@code Idempotency-Key}: with a key, a
     * retry returns the first call's stored response instead of creating a second location (or a second
     * org unit) or answering that the code is taken.
     */
    @Transactional
    public IdempotentResult<LocationView> create(@Nullable String idempotencyKey, CreateLocationCommand command) {
        return idempotency.executeOptional("organization.location.create", idempotencyKey,
                authorization.current().id(), command, 201, LocationView.class, () -> create(command));
    }

    @Transactional
    public LocationView create(CreateLocationCommand command) {
        UUID organizationId = command.organizationId();
        CreateLocationCommand.NewOrgUnit newUnit = command.newOrgUnit();

        // Authority before any existence check that could tell an unauthorised caller something (DoD §7).
        // A location with a brand-new org unit sits, for authority, under that unit's parent.
        UUID unitForContainer = newUnit != null ? newUnit.parentOrgUnitId() : command.operatedByOrgUnitId();
        requireManageAt(ContainerPolicy.containerOfLocation(organizationId, command.parentLocationId(), unitForContainer));
        if (newUnit != null) {
            authorization.require(OrganizationPermission.ORG_UNIT_MANAGE,
                    ContainerPolicy.containerOfOrgUnit(organizationId, newUnit.parentOrgUnitId()));
        } else {
            requireAuthorityOverUnit(command.operatedByOrgUnitId());
        }
        if (newUnit != null && command.operatedByOrgUnitId() != null) {
            throw new DomainException(LOCATION_ONE_ORG_UNIT_CHOICE,
                    "send either operatedByOrgUnitId or newOrgUnit, not both");
        }

        lockStructure(organizationId);
        // Before anything that depends on the organization (the code check, its existence): the container the caller
        // was authorised at must be inside THIS organization, or a manager in company A could probe company B.
        if (command.parentLocationId() != null
                && !organizationId.equals(locations.findOrganizationIdById(command.parentLocationId()).orElse(null))) {
            throw DomainException.notFound(LOCATION_NOT_FOUND, "parent location", command.parentLocationId());
        }
        requireActiveOrganization(organizationId);
        requireCodeAvailable(organizationId, command.code());
        LocationType type = requireUsableType(command.locationTypeId(), organizationId);
        if (command.parentLocationId() != null) {
            requireUsableParent(organizationId, command.parentLocationId());
            requireDepth(locations.depthOf(command.parentLocationId()) + 1);
        }

        UUID operatedBy = command.operatedByOrgUnitId();
        if (newUnit != null) {
            operatedBy = orgUnitService.createWithin(organizationId, newUnit.code(), newUnit.kind(), newUnit.name(),
                    newUnit.parentOrgUnitId()).getId();
        } else if (operatedBy != null) {
            requireUsableOrgUnit(organizationId, operatedBy);
        }

        Set<LocationCapability> capabilities = command.capabilities() != null
                ? command.capabilities() : type.getCapabilities();
        requireAuthorityForCapabilities(command.parentLocationId(), capabilities);
        Location location = locations.saveAndFlush(Location.create(organizationId, command.code(), command.name(),
                command.parentLocationId(), type.getId(), operatedBy, capabilities,
                command.address(), command.phone(), command.email()));

        if (newUnit != null) {
            orgUnitService.recordCreated(orgUnits.findById(operatedBy).orElseThrow());
        }
        audit.record("LOCATION.CREATED", "LOCATION", location.getId(), detail(
                "code", location.getCode().value(), "name", location.getName(), "type", type.getCode().value(),
                "parent", location.getParentLocationId(), "orgUnit", operatedBy,
                "capabilities", names(location.getCapabilities())));
        return toViews(List.of(location)).getFirst();
    }

    /**
     * A full replacement. What changed decides who may do it: a new name or contact detail needs
     * {@code LOCATION_MANAGE} at the location; a new parent, org unit, type or capability set also needs it
     * at the location's current container, and a move at the destination container as well.
     *
     * @param expectedVersion compared inside this transaction, after the lock, so a change committed between
     *                        the caller's read and this write is seen
     */
    @Transactional
    public LocationView update(UUID id, long expectedVersion, UpdateLocationCommand command) {
        requireRead(id);
        UUID organizationId = organizationOf(id);
        lockStructure(organizationId);
        Location location = require(id);
        location.requireVersion(expectedVersion);

        requireManageAt(ScopeRef.location(id));

        UUID oldParent = location.getParentLocationId();
        UUID oldUnit = location.getOperatedByOrgUnitId();
        UUID oldType = location.getLocationTypeId();
        Set<LocationCapability> oldCapabilities = location.getCapabilities();
        String oldName = location.getName();

        boolean moved = !Objects.equals(oldParent, command.parentLocationId())
                || !Objects.equals(oldUnit, command.operatedByOrgUnitId());
        boolean retyped = !Objects.equals(oldType, command.locationTypeId());
        boolean recapabilitied = !oldCapabilities.equals(command.capabilities());

        if (moved || retyped || recapabilitied) {
            requireManageAt(ContainerPolicy.containerOfLocation(organizationId, oldParent, oldUnit));
        }
        if (!Objects.equals(oldUnit, command.operatedByOrgUnitId())) {
            // The org unit is a dimension of authority of its own: with a parent location the container is the
            // parent whatever the unit says, so without this a sub-location's manager could hand it to any unit -
            // hiding it from the unit that answered for it, and misattributing every later stamp (rule 19).
            requireAuthorityOverUnit(oldUnit);
            requireAuthorityOverUnit(command.operatedByOrgUnitId());
        }
        if (moved) {
            requireManageAt(ContainerPolicy.containerOfLocation(organizationId,
                    command.parentLocationId(), command.operatedByOrgUnitId()));
            requireMovable(location, command.parentLocationId(), command.operatedByOrgUnitId());
        }
        if (moved) {
            requireAuthorityForCapabilities(command.parentLocationId(), command.capabilities());
        } else if (recapabilitied) {
            Set<LocationCapability> added = new HashSet<>(command.capabilities());
            added.removeAll(oldCapabilities);
            requireAuthorityForCapabilities(command.parentLocationId(), added);
        }
        LocationType newType = retyped ? requireUsableType(command.locationTypeId(), organizationId) : null;

        location.updateDetails(command.name(), command.address(), command.phone(), command.email());
        if (moved) {
            location.moveTo(command.parentLocationId(), command.operatedByOrgUnitId());
        }
        if (retyped) {
            location.retype(command.locationTypeId());
        }
        if (recapabilitied) {
            location.switchCapabilities(command.capabilities());
        }
        locations.saveAndFlush(location);

        if (retyped || !oldName.equals(location.getName())) {
            audit.record("LOCATION.UPDATED", "LOCATION", id, detail(
                    "fromName", oldName, "toName", location.getName(),
                    "fromType", oldType, "toType", newType == null ? null : newType.getCode().value()));
        }
        if (moved) {
            audit.record("LOCATION.MOVED", "LOCATION", id, detail(
                    "fromParent", oldParent, "toParent", command.parentLocationId(),
                    "fromOrgUnit", oldUnit, "toOrgUnit", command.operatedByOrgUnitId()));
        }
        if (recapabilitied) {
            audit.record("LOCATION.CAPABILITIES_CHANGED", "LOCATION", id, detail(
                    "from", names(oldCapabilities), "to", names(location.getCapabilities())));
        }
        return toViews(List.of(location)).getFirst();
    }

    @Transactional
    public LocationView archive(UUID id) {
        requireRead(id);
        UUID organizationId = organizationOf(id);
        lockStructure(organizationId);
        Location location = require(id);
        requireManageAt(containerOf(location));
        // Wait for every command holding the location (holdActive) to finish, and stop new ones, before asking
        // whether anything uses it - so a receipt or an order racing this archive is counted or refused, never lost.
        locations.lockForArchive(id);
        if (locations.existsByParentLocationIdAndStatus(id, LifecycleStatus.ACTIVE)) {
            throw DomainException.conflict(LOCATION_HAS_ACTIVE_CHILDREN,
                    location.getCode() + " still has active sub-locations; archive or move them first");
        }
        List<String> blockers = archiveGuards.orderedStream()
                .flatMap(guard -> guard.blockersOf(id).stream()).toList();
        if (!blockers.isEmpty()) {
            throw DomainException.conflict(LOCATION_IN_USE,
                    location.getName() + " (" + location.getCode() + ") cannot be archived yet: "
                            + String.join("; ", blockers) + ".",
                    Map.of("blockers", blockers));
        }
        location.archive();
        locations.saveAndFlush(location);
        audit.record("LOCATION.ARCHIVED", "LOCATION", id, detail("code", location.getCode().value()));
        return toViews(List.of(location)).getFirst();
    }

    /** Reactivating under an archived parent, org unit or organization is refused - it would be live inside something that is not. */
    @Transactional
    public LocationView activate(UUID id) {
        requireRead(id);
        UUID organizationId = organizationOf(id);
        lockStructure(organizationId);
        Location location = require(id);
        requireManageAt(containerOf(location));
        requireActiveOrganization(organizationId);
        if (location.getParentLocationId() != null) {
            requireUsableParent(organizationId, location.getParentLocationId());
        }
        if (location.getOperatedByOrgUnitId() != null) {
            requireUsableOrgUnit(organizationId, location.getOperatedByOrgUnitId());
        }
        location.activate();
        locations.saveAndFlush(location);
        audit.record("LOCATION.ACTIVATED", "LOCATION", id, detail("code", location.getCode().value()));
        return toViews(List.of(location)).getFirst();
    }

    // ---------------------------------------------------------------- published queries

    @Override
    public Optional<LocationView> findById(UUID id) {
        return locations.findAllWithCapabilities(List.of(id)).stream().findFirst()
                .map(location -> toViews(List.of(location)).getFirst());
    }

    @Override
    public Map<UUID, LocationView> findAllById(Collection<UUID> ids) {
        if (ids.isEmpty()) {
            return Map.of();
        }
        return toViews(locations.findAllWithCapabilities(Set.copyOf(ids))).stream()
                .collect(Collectors.toMap(LocationView::id, view -> view));
    }

    @Override
    public List<LocationView> findByOrganization(UUID organizationId) {
        return toViews(locations.findAllByOrganizationWithCapabilities(organizationId).stream()
                .filter(location -> !location.isSystem())
                .sorted(Comparator.comparing(Location::getCode))
                .toList());
    }

    @Override
    public Map<UUID, LocationRef> refsOf(Collection<UUID> ids) {
        if (ids.isEmpty()) {
            return Map.of();
        }
        return locations.refsByIdIn(Set.copyOf(ids)).stream()
                .collect(Collectors.toMap(LocationRepository.RefRow::getId,
                        row -> new LocationRef(row.getId(), row.getCode(), row.getName())));
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean holdActive(UUID locationId) {
        return locations.holdStatus(locationId).map(LifecycleStatus.ACTIVE.name()::equals).orElse(false);
    }

    @Override
    public Optional<LocationView> transitOf(UUID organizationId) {
        return locations.findByOrganizationIdAndUsage(organizationId, LocationUsage.TRANSIT)
                .map(location -> toViews(List.of(location)).getFirst());
    }

    @Override
    public LocationReach within(UUID organizationId, Collection<ScopeRef> scopes) {
        Set<UUID> orgUnitIds = new HashSet<>();
        Set<UUID> locationIds = new HashSet<>();
        for (ScopeRef scope : scopes) {
            switch (scope.type()) {
                case ORGANIZATION -> {
                    if (scope.id().equals(organizationId)) {
                        return LocationReach.EVERYTHING;
                    }
                }
                case ORG_UNIT -> orgUnitIds.add(scope.id());
                case LOCATION -> locationIds.add(scope.id());
                default -> {
                    // No other scope type reaches a location.
                }
            }
        }
        if (orgUnitIds.isEmpty() && locationIds.isEmpty()) {
            return LocationReach.of(Set.of());
        }
        return LocationReach.of(new HashSet<>(locations.reachableBy(organizationId,
                orgUnitIds.isEmpty() ? Set.of(NOTHING) : orgUnitIds,
                locationIds.isEmpty() ? Set.of(NOTHING) : locationIds)));
    }

    // ---------------------------------------------------------------- reads for the controller

    public LocationView getById(UUID id) {
        requireRead(id);
        return toViews(List.of(require(id))).getFirst();
    }

    /**
     * The organization's locations the caller may see, optionally narrowed. Everything is decided in one
     * reach query and one load, so the cost does not grow with the number of rows (DoD §5). Out of reach
     * reads as an empty list, indistinguishable from none (rule 16). The system transit location is never
     * listed. Bounded by the domain - a company's locations number in the hundreds - so a plain list, like
     * branches and warehouses before it.
     */
    public List<LocationView> listFor(UUID organizationId, @Nullable UUID locationTypeId,
                                      @Nullable LocationCapability capability, @Nullable UUID parentLocationId,
                                      @Nullable LifecycleStatus status, @Nullable String q) {
        CurrentUser caller = authorization.current();
        LocationReach reach = caller.superAdmin() ? LocationReach.EVERYTHING
                : within(organizationId, caller.scopesHolding(List.of(OrganizationPermission.LOCATION_READ)));
        if (reach.isEmpty()) {
            return List.of();
        }
        String search = SearchText.normalize(q);
        List<Location> matching = locations.findAllByOrganizationWithCapabilities(organizationId).stream()
                .filter(location -> !location.isSystem())
                .filter(location -> reach.contains(location.getId()))
                .filter(location -> locationTypeId == null || locationTypeId.equals(location.getLocationTypeId()))
                .filter(location -> capability == null || location.can(capability))
                .filter(location -> parentLocationId == null || parentLocationId.equals(location.getParentLocationId()))
                .filter(location -> status == null || location.getStatus() == status)
                .filter(location -> search == null
                        || location.getCode().value().toLowerCase(Locale.ROOT).startsWith(search)
                        || location.getName().toLowerCase(Locale.ROOT).contains(search))
                .sorted(Comparator.comparing(Location::getCode))
                .toList();
        return toViews(matching);
    }

    // ---------------------------------------------------------------- helpers

    private Location require(UUID id) {
        return locations.findAllWithCapabilities(List.of(id)).stream().findFirst()
                .orElseThrow(() -> DomainException.notFound(LOCATION_NOT_FOUND, "location", id));
    }

    private UUID organizationOf(UUID id) {
        return locations.findOrganizationIdById(id)
                .orElseThrow(() -> DomainException.notFound(LOCATION_NOT_FOUND, "location", id));
    }

    private static ScopeRef containerOf(Location location) {
        return ContainerPolicy.containerOfLocation(location.getOrganizationId(),
                location.getParentLocationId(), location.getOperatedByOrgUnitId());
    }

    private void requireActiveOrganization(UUID organizationId) {
        if (!organizations.existsByIdAndStatus(organizationId, LifecycleStatus.ACTIVE)) {
            // One code for "missing" and "archived": telling them apart would confirm that an
            // organization the caller cannot use exists.
            throw DomainException.conflict(LOCATION_ORGANIZATION_INACTIVE,
                    "organization " + organizationId + " does not exist or is archived",
                    Map.of("organizationId", organizationId.toString()));
        }
    }

    /**
     * A sub-location cannot be given an ability its parent lacks by the parent's own manager (rule 18 and 21): the
     * region that switched {@code SELL} off at a store would otherwise see its manager switch it back on through a
     * child. Granting what the parent cannot do takes authority over the <em>parent's</em> container. Abilities the
     * parent has, and top-level locations (whose container is already checked), need nothing more.
     */
    private void requireAuthorityForCapabilities(@Nullable UUID parentLocationId, Set<LocationCapability> wanted) {
        if (parentLocationId == null || wanted.isEmpty()) {
            return;
        }
        locations.findById(parentLocationId).ifPresent(parent -> {
            if (!parent.getCapabilities().containsAll(wanted)) {
                requireManageAt(ContainerPolicy.containerOfLocation(parent.getOrganizationId(),
                        parent.getParentLocationId(), parent.getOperatedByOrgUnitId()));
            }
        });
    }

    private void requireCodeAvailable(UUID organizationId, Code code) {
        if (locations.existsByOrganizationIdAndCode(organizationId, code)) {
            throw DomainException.conflict(LOCATION_CODE_TAKEN,
                    "location code " + code + " is already used in this organization", Map.of("code", code.value()));
        }
    }

    /** A system type, or this company's own, and active. Another company's id reads as absent. */
    private LocationType requireUsableType(UUID locationTypeId, UUID organizationId) {
        return types.findWithCapabilities(locationTypeId)
                .filter(type -> type.isActive() && (type.isSystem() || organizationId.equals(type.getOrganizationId())))
                .orElseThrow(() -> DomainException.notFound(LOCATION_TYPE_NOT_FOUND, "location type", locationTypeId));
    }

    /** The parent exists in this organization, is an ordinary location, and is active. */
    private Location requireUsableParent(UUID organizationId, UUID parentLocationId) {
        Location parent = locations.findById(parentLocationId)
                .filter(candidate -> candidate.getOrganizationId().equals(organizationId))
                .orElseThrow(() -> DomainException.notFound(LOCATION_NOT_FOUND, "parent location", parentLocationId));
        if (parent.isSystem()) {
            throw DomainException.conflict(LOCATION_IS_SYSTEM, "the system transit location cannot contain others");
        }
        if (!parent.isActive()) {
            throw DomainException.conflict(LOCATION_PARENT_INACTIVE,
                    "parent location " + parent.getCode() + " is archived");
        }
        return parent;
    }

    private void requireUsableOrgUnit(UUID organizationId, UUID orgUnitId) {
        OrgUnit unit = orgUnits.findById(orgUnitId)
                .filter(candidate -> candidate.getOrganizationId().equals(organizationId))
                .orElseThrow(() -> DomainException.notFound(ORG_UNIT_NOT_FOUND, "org unit", orgUnitId));
        if (!unit.isActive()) {
            throw DomainException.conflict(ORG_UNIT_INACTIVE, "org unit " + unit.getCode() + " is archived");
        }
    }

    /** Valid parent and org unit; not into its own subtree (a loop); the whole subtree still fits under the depth limit. */
    private void requireMovable(Location location, @Nullable UUID newParentLocationId, @Nullable UUID newOrgUnitId) {
        UUID organizationId = location.getOrganizationId();
        if (newOrgUnitId != null && !newOrgUnitId.equals(location.getOperatedByOrgUnitId())) {
            requireUsableOrgUnit(organizationId, newOrgUnitId);
        }
        if (newParentLocationId == null || newParentLocationId.equals(location.getParentLocationId())) {
            return;
        }
        requireUsableParent(organizationId, newParentLocationId);
        List<LocationRepository.DepthRow> subtree = locations.subtreeOf(location.getId());
        if (subtree.stream().anyMatch(row -> row.getId().equals(newParentLocationId))) {
            throw DomainException.conflict(LOCATION_PARENT_LOOP,
                    location.getCode() + " cannot be placed inside itself or one of its own sub-locations");
        }
        int height = subtree.stream().mapToInt(LocationRepository.DepthRow::getDepth).max().orElse(0);
        requireDepth(locations.depthOf(newParentLocationId) + 1 + height);
    }

    private static void requireDepth(int depth) {
        if (depth > Location.MAX_DEPTH) {
            throw DomainException.conflict(LOCATION_TOO_DEEP,
                    "locations may be nested at most " + Location.MAX_DEPTH + " levels deep");
        }
    }

    /**
     * Views for a batch: the business word for each type and the effective org unit of each location come
     * from one query each, however many locations there are.
     */
    private List<LocationView> toViews(List<Location> list) {
        if (list.isEmpty()) {
            return List.of();
        }
        Set<UUID> typeIds = list.stream().map(Location::getLocationTypeId).filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<UUID, String> typeCodes = new HashMap<>();
        if (!typeIds.isEmpty()) {
            types.codesByIdIn(typeIds).forEach(row -> typeCodes.put(row.getId(), row.getCode().value()));
        }
        Map<UUID, UUID> effective = new HashMap<>();
        locations.effectiveOrgUnits(list.stream().map(Location::getId).toList())
                .forEach(row -> effective.put(row.getLocationId(), row.getOrgUnitId()));
        return list.stream().map(location -> new LocationView(
                location.getId(), location.getOrganizationId(), location.getParentLocationId(), location.getUsage(),
                location.getLocationTypeId(), typeCodes.get(location.getLocationTypeId()),
                location.getOperatedByOrgUnitId(), effective.get(location.getId()),
                location.getCode(), location.getName(), location.getAddress(), location.getPhone(),
                location.getEmail(), location.getCapabilities(), location.getStatus(), location.getVersion()))
                .toList();
    }

    private static List<String> names(Set<LocationCapability> capabilities) {
        return capabilities.stream().map(Enum::name).sorted().toList();
    }

    /** An audit payload; a null value stays a null, which {@code Map.of} would refuse. */
    static Map<String, Object> detail(Object... keyValues) {
        Map<String, Object> map = new LinkedHashMap<>();
        for (int i = 0; i < keyValues.length; i += 2) {
            Object value = keyValues[i + 1];
            map.put((String) keyValues[i], value == null || value instanceof Collection<?> ? value : value.toString());
        }
        return map;
    }
}
