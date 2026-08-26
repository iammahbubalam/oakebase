package com.oakebase.organization.internal.domain;

import com.oakebase.shared.Address;
import com.oakebase.shared.Code;
import com.oakebase.shared.Text;
import com.oakebase.platform.api.jpa.LifecycleEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import java.util.Objects;
import java.util.UUID;

/**
 * An operational unit of an organization — a shop, a depot, a distribution centre.
 *
 * <p>The boundary that matters day to day: documents belong to a branch, users are scoped to
 * branches, and warehouses hang off them.
 *
 * <p>A separate aggregate root from {@link Organization}, not a child of it. One root would mean
 * loading a company loads every branch and warehouse, and editing one branch takes a version lock
 * on the whole company. "A branch belongs to an organization" holds through a foreign key and a
 * service-level check; it does not need transactional consistency, because branches do not move
 * between organizations. See docs/plans/01-organization.md.
 */
@Entity
@Table(name = "branch", schema = "organization")
public class Branch extends LifecycleEntity {

    /**
     * Plain id, no JPA association. A {@code @ManyToOne} here would let any caller walk from a
     * branch into the organization aggregate and mutate it outside its own transaction, which is
     * exactly what separate roots are meant to prevent.
     */
    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    @Column(name = "name", nullable = false, length = 200)
    private String name;

    @Embedded
    private Address address;

    @Column(name = "phone", length = 50)
    private String phone;

    @Column(name = "email", length = 200)
    private String email;

    protected Branch() {
    }

    private Branch(UUID organizationId, Code code, String name,
                   Address address, String phone, String email) {
        super(code);
        this.organizationId = Objects.requireNonNull(organizationId, "organizationId");
        apply(name, address, phone, email);
    }

    /**
     * @param organizationId an organization the caller has already confirmed exists and is active
     */
    public static Branch create(UUID organizationId, Code code, String name,
                                Address address, String phone, String email) {
        return new Branch(organizationId, code, name, address, phone, email);
    }

    /** Everything a branch may change. {@code code} and {@code organizationId} are absent. */
    public void update(String name, Address address, String phone, String email) {
        requireActive();
        apply(name, address, phone, email);
    }

    private void apply(String name, Address address, String phone, String email) {
        this.name = Text.required(name, "name");
        this.address = address == null ? Address.empty() : address;
        this.phone = Text.trimToNull(phone);
        this.email = Text.trimToNull(email);
    }

    public UUID getOrganizationId() {
        return organizationId;
    }

    public String getName() {
        return name;
    }

    public Address getAddress() {
        return address == null ? Address.empty() : address;
    }

    public String getPhone() {
        return phone;
    }

    public String getEmail() {
        return email;
    }

    @Override
    protected String describe() {
        return "branch " + getCode();
    }
}
