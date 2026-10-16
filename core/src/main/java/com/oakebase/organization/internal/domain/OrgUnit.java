package com.oakebase.organization.internal.domain;

import com.oakebase.organization.internal.error.OrganizationError;
import com.oakebase.platform.api.error.DomainException;
import com.oakebase.platform.api.jpa.LifecycleEntity;
import com.oakebase.shared.Code;
import com.oakebase.shared.Text;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import org.jspecify.annotations.Nullable;

import java.util.Objects;
import java.util.UUID;

/**
 * A unit of responsibility: a region, an area, a branch office, a department, a team (core plan 25).
 *
 * <p>It answers <em>who is responsible?</em> — whose profit or cost a sale is, and which manager's grant
 * reaches which locations. It holds no stock and has no address; where things physically are is a
 * {@link Location}, which is <em>operated by</em> an org unit. Org units are optional: a one-shop company
 * never has one.
 *
 * <p>{@code kind} is a free label, not a vocabulary a rule reads (rule 20). What can be checked from this
 * row alone — a unit is not its own parent — lives here; everything that needs another row (the parent
 * is in the same organization and active, no loop, not too deep) is the service's, which holds the
 * repository and the organization lock.
 */
@Entity
@Table(name = "org_unit", schema = "organization")
public class OrgUnit extends LifecycleEntity {

    /** Policy depth, counting the unit itself. The database refuses 32 as a backstop. */
    public static final int MAX_DEPTH = 12;

    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    @Column(name = "parent_org_unit_id")
    private UUID parentOrgUnitId;

    @Column(name = "kind", nullable = false, length = 30)
    private String kind;

    @Column(name = "name", nullable = false, length = 200)
    private String name;

    protected OrgUnit() {
    }

    private OrgUnit(UUID organizationId, Code code, String kind, String name, @Nullable UUID parentOrgUnitId) {
        super(code);
        this.organizationId = Objects.requireNonNull(organizationId, "organizationId");
        this.parentOrgUnitId = parentOrgUnitId;
        apply(kind, name);
    }

    /** @param organizationId an organization, and a parent, the caller has already confirmed exist and are active */
    public static OrgUnit create(UUID organizationId, Code code, String kind, String name,
                                 @Nullable UUID parentOrgUnitId) {
        return new OrgUnit(organizationId, code, kind, name, parentOrgUnitId);
    }

    public void update(String kind, String name) {
        requireActive();
        apply(kind, name);
    }

    /** @param newParent {@code null} makes it a top-level unit */
    public void moveTo(@Nullable UUID newParent) {
        requireActive();
        if (getId() != null && getId().equals(newParent)) {
            throw new DomainException(OrganizationError.ORG_UNIT_PARENT_LOOP,
                    describe() + " cannot be placed inside itself");
        }
        this.parentOrgUnitId = newParent;
    }

    private void apply(String kind, String name) {
        this.kind = Text.atMost(Text.required(kind, "kind"), 30, "kind");
        this.name = Text.required(name, "name");
    }

    public UUID getOrganizationId() {
        return organizationId;
    }

    public @Nullable UUID getParentOrgUnitId() {
        return parentOrgUnitId;
    }

    public String getKind() {
        return kind;
    }

    public String getName() {
        return name;
    }

    @Override
    protected String describe() {
        return "org unit " + getCode();
    }
}
