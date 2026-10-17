package com.oakebase.organization.internal.service;

import com.oakebase.organization.api.query.OrgUnitQuery;
import com.oakebase.organization.api.view.OrgUnitRef;
import com.oakebase.organization.api.view.OrgUnitView;
import com.oakebase.organization.internal.domain.ContainerPolicy;
import com.oakebase.organization.internal.domain.OrgUnit;
import com.oakebase.organization.internal.permission.OrganizationPermission;
import com.oakebase.organization.internal.persistence.LocationRepository;
import com.oakebase.organization.internal.persistence.OrgUnitRepository;
import com.oakebase.organization.internal.persistence.OrganizationRepository;
import com.oakebase.organization.internal.service.command.CreateOrgUnitCommand;
import com.oakebase.organization.internal.service.command.UpdateOrgUnitCommand;
import com.oakebase.platform.api.audit.AuditLog;
import com.oakebase.platform.api.error.DomainException;
import com.oakebase.platform.api.idempotency.IdempotencyGuard;
import com.oakebase.platform.api.idempotency.IdempotentResult;
import com.oakebase.platform.api.security.AuthorizationService;
import com.oakebase.platform.api.security.ScopeRef;
import com.oakebase.shared.Code;
import com.oakebase.shared.LifecycleStatus;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import static com.oakebase.organization.internal.error.OrganizationError.ORG_UNIT_CODE_TAKEN;
import static com.oakebase.organization.internal.error.OrganizationError.ORG_UNIT_HAS_ACTIVE_CHILDREN;
import static com.oakebase.organization.internal.error.OrganizationError.ORG_UNIT_INACTIVE;
import static com.oakebase.organization.internal.error.OrganizationError.ORG_UNIT_NOT_FOUND;
import static com.oakebase.organization.internal.error.OrganizationError.ORG_UNIT_OPERATES_ACTIVE_LOCATIONS;
import static com.oakebase.organization.internal.error.OrganizationError.ORG_UNIT_ORGANIZATION_INACTIVE;
import static com.oakebase.organization.internal.error.OrganizationError.ORG_UNIT_PARENT_LOOP;
import static com.oakebase.organization.internal.error.OrganizationError.ORG_UNIT_TOO_DEEP;

/**
 * The transaction boundary for org units (core plan 25).
 *
 * <p>What an org unit cannot enforce alone lives here because each needs another row: the organization
 * is active, the code is free, the parent exists in the same organization and is active, the new parent is
 * not one of the unit's own descendants, and the tree stays within {@link OrgUnit#MAX_DEPTH}. Every
 * structure write first takes the organization's advisory lock, so two concurrent moves cannot together
 * make a loop that the database trigger - which sees only committed rows - would pass.
 *
 * <p><strong>Authority is over the container, not the unit</strong> (rule 21): creating, moving or archiving
 * an org unit needs {@code ORG_UNIT_MANAGE} at its parent org unit, else the organization - and at the
 * destination when it moves. Renaming needs it at the unit itself. Otherwise a manager granted at one unit
 * could move it out from under its own regional manager.
 */
@Service
@Transactional(readOnly = true)
public class OrgUnitService implements OrgUnitQuery {

    private final AuthorizationService authorization;
    private final AuditLog audit;
    private final OrgUnitRepository orgUnits;
    private final LocationRepository locations;
    private final OrganizationRepository organizations;
    private final IdempotencyGuard idempotency;
    private final StructureVisibility visibility;

    OrgUnitService(OrgUnitRepository orgUnits, LocationRepository locations, OrganizationRepository organizations,
                   AuthorizationService authorization, AuditLog audit, IdempotencyGuard idempotency,
                   StructureVisibility visibility) {
        this.visibility = visibility;
        this.orgUnits = orgUnits;
        this.locations = locations;
        this.organizations = organizations;
        this.authorization = authorization;
        this.audit = audit;
        this.idempotency = idempotency;
    }

    // ---------------------------------------------------------------- authorization

    /**
     * An org unit is readable by anyone who holds {@code ORG_UNIT_READ} at it, or who acts beneath it (core plan 29):
     * the units a person's own grants sit in or under, and the chain above the places they work at. Otherwise 404,
     * not 403 - a 403 would confirm the org unit exists (rule 16) - and the denial is audited. Also the first gate
     * of every structure write: a caller who may see the unit but lacks the manage authority then gets the ordinary
     * 403 from the check that follows.
     */
    private void requireRead(UUID orgUnitId) {
        if (authorization.has(OrganizationPermission.ORG_UNIT_READ, ScopeRef.orgUnit(orgUnitId))) {
            return;
        }
        boolean visible = orgUnits.findOrganizationIdById(orgUnitId)
                .map(organizationId -> {
                    Set<UUID> seen = visibility.visibleOrgUnits(organizationId, authorization.current(),
                            OrganizationPermission.ORG_UNIT_READ);
                    return seen == null || seen.contains(orgUnitId);
                })
                .orElse(false);
        if (visible) {
            return;
        }
        audit.record("SECURITY.PERMISSION_DENIED", "SCOPE", orgUnitId,
                Map.of("permission", OrganizationPermission.ORG_UNIT_READ.code(),
                        "scopeType", "ORG_UNIT",
                        "principal", authorization.current().id().toString()));
        throw new DomainException(ORG_UNIT_NOT_FOUND, "No org unit with id " + orgUnitId + ".");
    }

    private void lockStructure(UUID organizationId) {
        locations.lockStructure("org-structure:" + organizationId);
    }

    // ---------------------------------------------------------------- commands

    @Transactional
    public IdempotentResult<OrgUnitView> create(@Nullable String idempotencyKey, CreateOrgUnitCommand command) {
        return idempotency.executeOptional("organization.orgUnit.create", idempotencyKey,
                authorization.current().id(), command, 201, OrgUnitView.class, () -> create(command));
    }

    @Transactional
    public OrgUnitView create(CreateOrgUnitCommand command) {
        // Authority first: before any existence check that could tell an unauthorised caller something.
        authorization.require(OrganizationPermission.ORG_UNIT_MANAGE,
                ContainerPolicy.containerOfOrgUnit(command.organizationId(), command.parentOrgUnitId()));
        lockStructure(command.organizationId());
        OrgUnit unit = createWithin(command.organizationId(), command.code(), command.kind(), command.name(),
                command.parentOrgUnitId());
        recordCreated(unit);
        return toView(unit);
    }

    /**
     * Creates and saves an org unit for a caller that has already been authorized and has taken the
     * organization lock - {@link LocationService} making a location's org unit in the same call.
     */
    OrgUnit createWithin(UUID organizationId, Code code, String kind, String name, @Nullable UUID parentOrgUnitId) {
        requireActiveOrganization(organizationId);
        if (orgUnits.existsByOrganizationIdAndCode(organizationId, code)) {
            throw DomainException.conflict(ORG_UNIT_CODE_TAKEN,
                    "org unit code " + code + " is already used in this organization", Map.of("code", code.value()));
        }
        if (parentOrgUnitId != null) {
            requireUsableParent(organizationId, parentOrgUnitId);
            requireDepth(orgUnits.depthOf(parentOrgUnitId) + 1);
        }
        return orgUnits.saveAndFlush(OrgUnit.create(organizationId, code, kind, name, parentOrgUnitId));
    }

    /**
     * The audit entry for {@link #createWithin}, written by the caller once everything it was creating is flushed:
     * a location refused after its new org unit was saved rolls the unit back, and must not leave an entry saying
     * the unit exists (the audit is written last, never first).
     */
    void recordCreated(OrgUnit unit) {
        audit.record("ORG_UNIT.CREATED", "ORG_UNIT", unit.getId(), LocationService.detail(
                "code", unit.getCode().value(), "kind", unit.getKind(), "name", unit.getName(),
                "parent", unit.getParentOrgUnitId()));
    }

    @Transactional
    public OrgUnitView update(UUID id, long expectedVersion, UpdateOrgUnitCommand command) {
        requireRead(id);
        UUID organizationId = organizationOf(id);
        lockStructure(organizationId);
        OrgUnit unit = require(id);
        unit.requireVersion(expectedVersion);

        // Renaming is the unit's own manager's edit; moving it takes authority at both containers.
        authorization.require(OrganizationPermission.ORG_UNIT_MANAGE, ScopeRef.orgUnit(id));
        UUID oldParent = unit.getParentOrgUnitId();
        boolean moved = !Objects.equals(oldParent, command.parentOrgUnitId());
        if (moved) {
            authorization.require(OrganizationPermission.ORG_UNIT_MANAGE,
                    ContainerPolicy.containerOfOrgUnit(organizationId, oldParent));
            authorization.require(OrganizationPermission.ORG_UNIT_MANAGE,
                    ContainerPolicy.containerOfOrgUnit(organizationId, command.parentOrgUnitId()));
            requireMovable(unit, command.parentOrgUnitId());
        }

        String oldKind = unit.getKind();
        String oldName = unit.getName();
        unit.update(command.kind(), command.name());
        if (moved) {
            unit.moveTo(command.parentOrgUnitId());
        }
        orgUnits.saveAndFlush(unit);

        if (!oldKind.equals(unit.getKind()) || !oldName.equals(unit.getName())) {
            audit.record("ORG_UNIT.UPDATED", "ORG_UNIT", id, LocationService.detail(
                    "fromKind", oldKind, "toKind", unit.getKind(), "fromName", oldName, "toName", unit.getName()));
        }
        if (moved) {
            audit.record("ORG_UNIT.MOVED", "ORG_UNIT", id, LocationService.detail(
                    "fromParent", oldParent, "toParent", command.parentOrgUnitId()));
        }
        return toView(unit);
    }

    @Transactional
    public OrgUnitView archive(UUID id) {
        requireRead(id);
        UUID organizationId = organizationOf(id);
        lockStructure(organizationId);
        OrgUnit unit = require(id);
        authorization.require(OrganizationPermission.ORG_UNIT_MANAGE,
                ContainerPolicy.containerOfOrgUnit(organizationId, unit.getParentOrgUnitId()));
        if (orgUnits.existsByParentOrgUnitIdAndStatus(id, LifecycleStatus.ACTIVE)) {
            throw DomainException.conflict(ORG_UNIT_HAS_ACTIVE_CHILDREN,
                    unit.getCode() + " still has active sub-units; archive or move them first");
        }
        if (locations.existsByOperatedByOrgUnitIdAndStatus(id, LifecycleStatus.ACTIVE)) {
            throw DomainException.conflict(ORG_UNIT_OPERATES_ACTIVE_LOCATIONS,
                    unit.getCode() + " still operates active locations; move them to another org unit first");
        }
        unit.archive();
        orgUnits.saveAndFlush(unit);
        audit.record("ORG_UNIT.ARCHIVED", "ORG_UNIT", id, LocationService.detail("code", unit.getCode().value()));
        return toView(unit);
    }

    @Transactional
    public OrgUnitView activate(UUID id) {
        requireRead(id);
        UUID organizationId = organizationOf(id);
        lockStructure(organizationId);
        OrgUnit unit = require(id);
        authorization.require(OrganizationPermission.ORG_UNIT_MANAGE,
                ContainerPolicy.containerOfOrgUnit(organizationId, unit.getParentOrgUnitId()));
        requireActiveOrganization(organizationId);
        if (unit.getParentOrgUnitId() != null) {
            requireUsableParent(organizationId, unit.getParentOrgUnitId());
        }
        unit.activate();
        orgUnits.saveAndFlush(unit);
        audit.record("ORG_UNIT.ACTIVATED", "ORG_UNIT", id, LocationService.detail("code", unit.getCode().value()));
        return toView(unit);
    }

    // ---------------------------------------------------------------- queries

    @Override
    public Optional<OrgUnitView> findById(UUID id) {
        return orgUnits.findById(id).map(OrgUnitService::toView);
    }

    @Override
    public Set<UUID> subtreeIds(UUID orgUnitId) {
        return orgUnits.subtreeOf(orgUnitId).stream().map(OrgUnitRepository.DepthRow::getId)
                .collect(Collectors.toSet());
    }

    @Override
    public Map<UUID, OrgUnitRef> refsOf(Collection<UUID> ids) {
        if (ids.isEmpty()) {
            return Map.of();
        }
        return orgUnits.refsByIdIn(Set.copyOf(ids)).stream()
                .collect(Collectors.toMap(OrgUnitRepository.RefRow::getId,
                        row -> new OrgUnitRef(row.getId(), row.getCode(), row.getName())));
    }

    public OrgUnitView getById(UUID id) {
        requireRead(id);
        return toView(require(id));
    }

    /**
     * The org units the caller may see: every one for an organization-wide reader, otherwise the units at or
     * beneath one where the caller holds {@code ORG_UNIT_READ}, the units at or beneath one where they hold any
     * permission, and the chain above the places they act in (core plan 29, {@link StructureVisibility}). Out of
     * reach reads as an empty list (rule 16). Bounded by the domain - a company's org units number in the hundreds -
     * so a plain list like the branches and warehouses they replaced, not a cursor page.
     */
    public List<OrgUnitView> listFor(UUID organizationId) {
        List<OrgUnit> all = orgUnits.findByOrganizationIdOrderByCodeAsc(organizationId);
        Set<UUID> visible = visibility.visibleOrgUnits(organizationId, authorization.current(),
                OrganizationPermission.ORG_UNIT_READ);
        if (visible == null) {
            return all.stream().map(OrgUnitService::toView).toList();
        }
        return all.stream().filter(unit -> visible.contains(unit.getId())).map(OrgUnitService::toView).toList();
    }

    // ---------------------------------------------------------------- helpers

    private OrgUnit require(UUID id) {
        return orgUnits.findById(id).orElseThrow(() -> DomainException.notFound(ORG_UNIT_NOT_FOUND, "org unit", id));
    }

    private UUID organizationOf(UUID id) {
        return orgUnits.findOrganizationIdById(id)
                .orElseThrow(() -> DomainException.notFound(ORG_UNIT_NOT_FOUND, "org unit", id));
    }

    private void requireActiveOrganization(UUID organizationId) {
        if (!organizations.existsByIdAndStatus(organizationId, LifecycleStatus.ACTIVE)) {
            // One code for "missing" and "archived": telling them apart would confirm that an
            // organization the caller cannot use exists.
            throw DomainException.conflict(ORG_UNIT_ORGANIZATION_INACTIVE,
                    "organization " + organizationId + " does not exist or is archived",
                    Map.of("organizationId", organizationId.toString()));
        }
    }

    /** The parent exists in this organization and is active. Another company's id reads as absent. */
    private void requireUsableParent(UUID organizationId, UUID parentOrgUnitId) {
        OrgUnit parent = orgUnits.findById(parentOrgUnitId)
                .filter(candidate -> candidate.getOrganizationId().equals(organizationId))
                .orElseThrow(() -> DomainException.notFound(ORG_UNIT_NOT_FOUND, "parent org unit", parentOrgUnitId));
        if (!parent.isActive()) {
            throw DomainException.conflict(ORG_UNIT_INACTIVE, "parent org unit " + parent.getCode() + " is archived");
        }
    }

    /** Not into its own subtree (a loop), and the whole subtree must still fit under the depth limit. */
    private void requireMovable(OrgUnit unit, @Nullable UUID newParentOrgUnitId) {
        if (newParentOrgUnitId == null) {
            return;
        }
        requireUsableParent(unit.getOrganizationId(), newParentOrgUnitId);
        List<OrgUnitRepository.DepthRow> subtree = orgUnits.subtreeOf(unit.getId());
        if (subtree.stream().anyMatch(row -> row.getId().equals(newParentOrgUnitId))) {
            throw DomainException.conflict(ORG_UNIT_PARENT_LOOP,
                    unit.getCode() + " cannot be placed inside itself or one of its own sub-units");
        }
        int height = subtree.stream().mapToInt(OrgUnitRepository.DepthRow::getDepth).max().orElse(0);
        requireDepth(orgUnits.depthOf(newParentOrgUnitId) + 1 + height);
    }

    private static void requireDepth(int depth) {
        if (depth > OrgUnit.MAX_DEPTH) {
            throw DomainException.conflict(ORG_UNIT_TOO_DEEP,
                    "org units may be nested at most " + OrgUnit.MAX_DEPTH + " levels deep");
        }
    }

    private static OrgUnitView toView(OrgUnit unit) {
        return new OrgUnitView(unit.getId(), unit.getOrganizationId(), unit.getParentOrgUnitId(), unit.getKind(),
                unit.getCode(), unit.getName(), unit.getStatus(), unit.getVersion());
    }
}
