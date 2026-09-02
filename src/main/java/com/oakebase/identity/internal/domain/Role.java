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
import java.util.Set;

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

    private Role(Code code, String name, String description,
                 Collection<String> permissionCodes, boolean systemRole) {
        super(code);
        this.name = Text.required(name, "name");
        this.description = Text.trimToNull(description);
        this.systemRole = systemRole;
        replacePermissions(permissionCodes);
    }

    public static Role create(Code code, String name, String description,
                              Collection<String> permissionCodes) {
        return new Role(code, name, description, permissionCodes, false);
    }

    /** Only the seed calls this. There is no endpoint that can create a system role. */
    public static Role createSystem(Code code, String name, String description,
                                    Collection<String> permissionCodes) {
        return new Role(code, name, description, permissionCodes, true);
    }

    // ---------------------------------------------------------------- behaviour

    /**
     * Whether the caller's own permissions are enough to grant this role's — the subset rule, and
     * the second half of privilege-escalation prevention (plan 02 §8 R2). Asked here rather than
     * in the service so it cannot be skipped by a second code path.
     */
    /**
     * The subset rule, R2. True when every permission this role grants is one the actor already
     * holds — which is what stops someone who may manage roles from building one that grants more
     * than they have and then having it assigned to them.
     */
    public boolean isWithin(Set<String> actorPermissionCodes) {
        return actorPermissionCodes.containsAll(permissionCodes);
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

    /** Unmodifiable: a role's permissions change only through {@link #update}. */
    public Set<String> getPermissionCodes() {
        return Set.copyOf(permissionCodes);
    }

    @Override
    protected String describe() {
        return "role " + getCode();
    }
}
