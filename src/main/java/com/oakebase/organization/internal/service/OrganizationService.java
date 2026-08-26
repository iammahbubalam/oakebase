package com.oakebase.organization.internal.service;

import com.oakebase.organization.api.OrganizationQuery;
import com.oakebase.organization.api.OrganizationView;
import com.oakebase.organization.internal.domain.Organization;
import com.oakebase.organization.internal.persistence.BranchRepository;
import com.oakebase.organization.internal.persistence.OrganizationRepository;
import com.oakebase.platform.api.DomainException;
import com.oakebase.shared.Code;
import com.oakebase.shared.LifecycleStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static com.oakebase.organization.internal.service.OrganizationError.ORGANIZATION_CODE_TAKEN;
import static com.oakebase.organization.internal.service.OrganizationError.ORGANIZATION_HAS_ACTIVE_BRANCHES;
import static com.oakebase.organization.internal.service.OrganizationError.ORGANIZATION_NOT_FOUND;

/**
 * The transaction boundary for organizations.
 *
 * <p>Orchestrates; it does not decide. Whether a fiscal month is legal, whether a timezone parses,
 * whether an archived row may be edited — all of that lives in {@link Organization}, tested without
 * a database. What lives here is the part an aggregate cannot know on its own: uniqueness, and
 * whether other aggregates block the operation.
 *
 * <p>One command, one method, one transaction. {@code @Transactional} appears nowhere else in the
 * module, and the boundary test enforces that.
 */
@Service
@Transactional(readOnly = true)
public class OrganizationService implements OrganizationQuery {

    private final OrganizationRepository organizations;
    private final BranchRepository branches;

    OrganizationService(OrganizationRepository organizations, BranchRepository branches) {
        this.organizations = organizations;
        this.branches = branches;
    }

    // ---------------------------------------------------------------- commands

    @Transactional
    public OrganizationView create(CreateOrganizationCommand command) {
        requireCodeAvailable(command.code());

        Organization organization = Organization.create(
                command.code(), command.name(), command.legalName(), command.bin(),
                command.baseCurrency(), command.fiscalYearStartMonth(), command.timezone());

        return toView(organizations.save(organization));
    }

    @Transactional
    public OrganizationView update(UUID id, UpdateOrganizationCommand command) {
        Organization organization = require(id);
        organization.update(command.name(), command.legalName(), command.bin(),
                command.fiscalYearStartMonth(), command.timezone());
        return toView(organization);
    }

    /**
     * Archiving is blocked while live branches remain. The check spans aggregates, so it cannot
     * live in {@link Organization} — an aggregate may not reach into a repository.
     */
    @Transactional
    public OrganizationView archive(UUID id) {
        Organization organization = require(id);

        if (branches.existsByOrganizationIdAndStatus(id, LifecycleStatus.ACTIVE)) {
            throw DomainException.conflict(ORGANIZATION_HAS_ACTIVE_BRANCHES,
                    "organization " + organization.getCode()
                            + " still has active branches; archive them first");
        }

        organization.archive();
        return toView(organization);
    }

    @Transactional
    public OrganizationView activate(UUID id) {
        Organization organization = require(id);
        organization.activate();
        return toView(organization);
    }

    // ---------------------------------------------------------------- queries

    public List<OrganizationView> findAll() {
        return organizations.findAll().stream().map(OrganizationService::toView).toList();
    }

    @Override
    public Optional<OrganizationView> findById(UUID id) {
        return organizations.findById(id).map(OrganizationService::toView);
    }

    @Override
    public boolean existsAndActive(UUID id) {
        return organizations.findById(id).filter(Organization::isActive).isPresent();
    }

    @Override
    public ZoneId timezoneOf(UUID id) {
        return require(id).getTimezone();
    }

    /** Used by the web layer, which needs the entity's version for an ETag. */
    Organization require(UUID id) {
        return organizations.findById(id)
                .orElseThrow(() -> DomainException.notFound(
                        ORGANIZATION_NOT_FOUND, "organization", id));
    }

    // ---------------------------------------------------------------- helpers

    private void requireCodeAvailable(Code code) {
        if (organizations.existsByCode(code)) {
            throw DomainException.conflict(ORGANIZATION_CODE_TAKEN,
                    "organization code " + code + " is already in use",
                    Map.of("code", code.value()));
        }
    }

    static OrganizationView toView(Organization organization) {
        return new OrganizationView(
                organization.getId(),
                organization.getCode(),
                organization.getName(),
                organization.getLegalName(),
                organization.getBin(),
                organization.getBaseCurrency(),
                organization.getFiscalYearStartMonth(),
                organization.getTimezone(),
                organization.getStatus(),
                organization.getVersion());
    }
}
