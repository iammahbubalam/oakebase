package com.oakebase.identity.internal.domain;

import com.oakebase.identity.internal.error.IdentityError;
import com.oakebase.platform.api.error.DomainException;
import com.oakebase.platform.api.jpa.LifecycleEntity;
import com.oakebase.shared.Code;
import com.oakebase.shared.Text;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Table;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * A named set of permissions. Data, not code — which is the property the whole design exists to
 * protect: a new role is a row, never a new Java class.
 *
 * <p>No hierarchy and no inheritance. A supervisor role lists the operator's permissions plus its
 * own. Inheritance would produce grants nobody can explain, and "why can this user do that" is the
 * question an RBAC system must always be able to answer in one lookup.
 *
 * <p>The permission set is an {@code @ElementCollection} of codes rather than a relationship to a
 * {@code Permission} entity. The codes are owned by the modules that declared them, so there is
 * nothing here to associate with — and a role's permissions are genuinely part of the role, loaded
 * and saved with it.
 */
@Entity
@Table(name = "role", schema = "identity")
public class Role extends LifecycleEntity {

    /**
     * The organization this role was defined for and may be assigned within, or {@code null} for a
     * platform-wide role. Immutable — moving a role between organizations would let it retroactively
     * apply somewhere it never should have.
     *
     * <p>Borrows the shape GCP IAM custom roles and Kubernetes' {@code Role} vs {@code ClusterRole}
     * already use: a role definition carries the scope it was defined at, and it may be assigned at
     * that scope or narrower, never elsewhere. {@code null} here is not a special case bolted onto
     * the schema — it is the honest description of a role defined above any single organization.
     * {@code SUPER_ADMIN} is the one row where that is true today.
     */
    @Column(name = "organization_id", updatable = false)
    private UUID organizationId;

    @Column(name = "name", nullable = false, length = 100)
    private String name;

    @Column(name = "description", length = 500)
    private String description;

    /**
     * Seeded roles: assignable, never editable or deletable. Without this, {@code SUPER_ADMIN} is
     * one careless update away from harmless.
     */
    @Column(name = "system_role", nullable = false, updatable = false)
    private boolean systemRole;

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(
            name = "role_permission", schema = "identity",
            joinColumns = @JoinColumn(name = "role_id"))
    @Column(name = "permission_code", nullable = false, length = 100)
    private Set<String> permissionCodes = new LinkedHashSet<>();

    protected Role() {
    }

    private Role(UUID organizationId, Code code, String name, String description,
                 Collection<String> permissionCodes, boolean systemRole) {
        super(code);
        this.organizationId = organizationId;
        this.name = Text.required(name, "name");
        this.description = Text.trimToNull(description);
        this.systemRole = systemRole;
        replacePermissions(permissionCodes);
    }

    public static Role create(UUID organizationId, Code code, String name, String description,
                              Collection<String> permissionCodes) {
        return new Role(Objects.requireNonNull(organizationId, "organizationId"),
                code, name, description, permissionCodes, false);
    }

    /**
     * Only the seed calls this. There is no endpoint that can create a system role.
     *
     * <p>{@code organizationId} is left {@code null} here, always — a system role is platform-wide
     * by construction. The database CHECK ({@code organization_id IS NULL) = system_role}) backs
     * this even against a bug that bypassed the aggregate.
     */
    public static Role createSystem(Code code, String name, String description,
                                    Collection<String> permissionCodes) {
        return new Role(null, code, name, description, permissionCodes, true);
    }

    // ---------------------------------------------------------------- behaviour

    /**
     * Whether this role's definition sits above any single organization.
     *
     * <p>The question that actually decides "does assigning this role need a super admin" — not
     * {@link #isSystemRole()}, which means <em>immutable and seeded</em> and happens, today, to
     * coincide with this. The two are enforced to agree by a database CHECK precisely so that
     * coincidence cannot silently drift into two different meanings for one boolean.
     */
    public boolean isPlatformWide() {
        return organizationId == null;
    }

    /**
     * Whether this role belongs to the given organization. A platform-wide role belongs to none —
     * it is available everywhere through {@link #isPlatformWide()}, never through this.
     */
    public boolean belongsTo(UUID candidateOrganizationId) {
        return organizationId != null && organizationId.equals(candidateOrganizationId);
    }

    /** Whether this role carries any permission over {@code identity} itself — see R4. */
    public boolean grantsIdentityPermissions() {
        return permissionCodes.stream().anyMatch(code -> code.startsWith("IDENTITY."));
    }

    public void update(String name, String description, Collection<String> permissionCodes) {
        requireEditable();
        requireActive();
        this.name = Text.required(name, "name");
        this.description = Text.trimToNull(description);
        replacePermissions(permissionCodes);
    }

    @Override
    public void archive() {
        requireEditable();
        super.archive();
    }

    /**
     * @throws DomainException {@code IDENTITY.ROLE_IS_SYSTEM}. A {@code DomainException} rather
     *         than an {@code IllegalStateException}: the latter is not mapped by the exception
     *         handler, so editing a system role answered 500 — an internal error, when it is a
     *         perfectly ordinary refusal the caller should be told about.
     */
    private void requireEditable() {
        if (systemRole) {
            throw new DomainException(IdentityError.ROLE_IS_SYSTEM,
                    "Role " + getCode() + " is a system role and cannot be modified.");
        }
    }

    private void replacePermissions(Collection<String> codes) {
        if (codes == null || codes.isEmpty()) {
            throw new DomainException(IdentityError.ROLE_EMPTY,
                    "A role must grant at least one permission.");
        }
        // A new set rather than clear()+addAll(): Hibernate tracks the collection instance, and
        // reassigning an @ElementCollection field is the shape it handles predictably.
        this.permissionCodes = new LinkedHashSet<>(codes);
    }

    public String getName() {
        return name;
    }

    public String getDescription() {
        return description;
    }

    public boolean isSystemRole() {
        return systemRole;
    }

    public UUID getOrganizationId() {
        return organizationId;
    }

    /** Unmodifiable: a role's permissions change only through {@link #update}. */
    public Set<String> getPermissionCodes() {
        return Set.copyOf(permissionCodes);
    }

    @Override
    protected String describe() {
        return "role " + getCode();
    }
}
