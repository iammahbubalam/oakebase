package com.oakebase.organization.internal.service;

import com.oakebase.organization.internal.service.command.CreateBranchCommand;
import com.oakebase.organization.internal.service.command.UpdateBranchCommand;
import com.oakebase.organization.api.query.BranchQuery;
import com.oakebase.organization.api.view.BranchView;
import com.oakebase.organization.internal.domain.Branch;
import com.oakebase.organization.internal.persistence.BranchRepository;
import com.oakebase.organization.internal.persistence.OrganizationRepository;
import com.oakebase.organization.internal.persistence.WarehouseRepository;
import com.oakebase.platform.api.error.DomainException;
import com.oakebase.shared.Code;
import com.oakebase.shared.LifecycleStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static com.oakebase.organization.internal.error.OrganizationError.BRANCH_CODE_TAKEN;
import static com.oakebase.organization.internal.error.OrganizationError.BRANCH_HAS_ACTIVE_WAREHOUSES;
import static com.oakebase.organization.internal.error.OrganizationError.BRANCH_NOT_FOUND;
import static com.oakebase.organization.internal.error.OrganizationError.BRANCH_ORGANIZATION_INACTIVE;

/**
 * The transaction boundary for branches.
 *
 * <p>Three things live here that {@link Branch} cannot enforce alone, because each needs a
 * repository: the owning organization exists and is active, the code is free within that
 * organization, and no active warehouse blocks archiving.
 */
@Service
@Transactional(readOnly = true)
public class BranchService implements BranchQuery {

    private final BranchRepository branches;
    private final OrganizationRepository organizations;
    private final WarehouseRepository warehouses;

    BranchService(BranchRepository branches,
                  OrganizationRepository organizations,
                  WarehouseRepository warehouses) {
        this.branches = branches;
        this.organizations = organizations;
        this.warehouses = warehouses;
    }

    // ---------------------------------------------------------------- commands

    @Transactional
    public BranchView create(CreateBranchCommand command) {
        requireActiveOrganization(command.organizationId());
        requireCodeAvailable(command.organizationId(), command.code());

        Branch branch = Branch.create(command.organizationId(), command.code(), command.name(),
                command.address(), command.phone(), command.email());

        return toView(branches.save(branch));
    }

    @Transactional
    public BranchView update(UUID id, UpdateBranchCommand command) {
        Branch branch = require(id);
        branch.update(command.name(), command.address(), command.phone(), command.email());
        branches.flush();
        return toView(branch);
    }

    @Transactional
    public BranchView archive(UUID id) {
        Branch branch = require(id);

        if (warehouses.existsByBranchIdAndStatus(id, LifecycleStatus.ACTIVE)) {
            throw DomainException.conflict(BRANCH_HAS_ACTIVE_WAREHOUSES,
                    "branch " + branch.getCode()
                            + " still has active warehouses; archive them first");
        }

        branch.archive();
        branches.flush();
        return toView(branch);
    }

    /**
     * Reactivating under an archived organization is refused. Otherwise a branch could become
     * live inside a company that is not, and every downstream scope check would silently accept it.
     */
    @Transactional
    public BranchView activate(UUID id) {
        Branch branch = require(id);
        requireActiveOrganization(branch.getOrganizationId());
        branch.activate();
        branches.flush();
        return toView(branch);
    }

    // ---------------------------------------------------------------- queries

    @Override
    public Optional<BranchView> findById(UUID id) {
        return branches.findById(id).map(BranchService::toView);
    }

    @Override
    public boolean existsAndActive(UUID id) {
        return branches.existsByIdAndStatus(id, LifecycleStatus.ACTIVE);
    }

    @Override
    public List<BranchView> findByOrganization(UUID organizationId) {
        return branches.findByOrganizationIdOrderByCodeAsc(organizationId).stream()
                .map(BranchService::toView)
                .toList();
    }

    /**
     * The read a controller needs: the view, or a 404. Keeps error codes out of the web layer —
     * a controller that constructs its own {@code NOT_FOUND} is a second place the taxonomy can
     * drift.
     */
    public BranchView getById(UUID id) {
        return toView(require(id));
    }

    private Branch require(UUID id) {
        return branches.findById(id)
                .orElseThrow(() -> DomainException.notFound(BRANCH_NOT_FOUND, "branch", id));
    }

    // ---------------------------------------------------------------- helpers

    private void requireActiveOrganization(UUID organizationId) {
        if (!organizations.existsByIdAndStatus(organizationId, LifecycleStatus.ACTIVE)) {
            // Deliberately one code for "missing" and "archived". Distinguishing them tells a
            // caller that an organization it cannot use nonetheless exists.
            throw DomainException.conflict(BRANCH_ORGANIZATION_INACTIVE,
                    "organization " + organizationId + " does not exist or is archived",
                    Map.of("organizationId", organizationId.toString()));
        }
    }

    private void requireCodeAvailable(UUID organizationId, Code code) {
        if (branches.existsByOrganizationIdAndCode(organizationId, code)) {
            throw DomainException.conflict(BRANCH_CODE_TAKEN,
                    "branch code " + code + " is already used in this organization",
                    Map.of("code", code.value()));
        }
    }

    private static BranchView toView(Branch branch) {
        return new BranchView(
                branch.getId(),
                branch.getOrganizationId(),
                branch.getCode(),
                branch.getName(),
                branch.getAddress(),
                branch.getPhone(),
                branch.getEmail(),
                branch.getStatus(),
                branch.getVersion());
    }
}
