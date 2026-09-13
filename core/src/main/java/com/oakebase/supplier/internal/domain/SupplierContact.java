package com.oakebase.supplier.internal.domain;

import com.oakebase.platform.api.jpa.AuditableEntity;
import com.oakebase.shared.Text;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import java.util.Objects;
import java.util.UUID;

/** One of a supplier's contacts. Same shape as {@link SupplierAddress} — see its javadoc. */
@Entity
@Table(name = "supplier_contact", schema = "supplier")
public class SupplierContact extends AuditableEntity {

    @Column(name = "supplier_id", nullable = false, updatable = false)
    private UUID supplierId;

    @Column(name = "name", nullable = false, length = 200)
    private String name;

    @Column(name = "designation", length = 100)
    private String designation;

    @Column(name = "phone", length = 50)
    private String phone;

    @Column(name = "email", length = 200)
    private String email;

    @Column(name = "is_primary", nullable = false)
    private boolean primary;

    protected SupplierContact() {
    }

    private SupplierContact(UUID supplierId, String name, String designation, String phone,
                            String email, boolean primary) {
        this.supplierId = Objects.requireNonNull(supplierId, "supplierId");
        apply(name, designation, phone, email, primary);
    }

    /** @param supplierId a supplier the caller has already confirmed belongs to their organization */
    public static SupplierContact create(UUID supplierId, String name, String designation,
                                         String phone, String email, boolean primary) {
        return new SupplierContact(supplierId, name, designation, phone, email, primary);
    }

    public void update(String name, String designation, String phone, String email,
                       boolean primary) {
        apply(name, designation, phone, email, primary);
    }

    private void apply(String name, String designation, String phone, String email,
                       boolean primary) {
        this.name = Text.required(name, "name");
        this.designation = Text.trimToNull(designation);
        this.phone = Text.trimToNull(phone);
        this.email = Text.trimToNull(email);
        this.primary = primary;
    }

    public UUID getSupplierId() {
        return supplierId;
    }

    public String getName() {
        return name;
    }

    public String getDesignation() {
        return designation;
    }

    public String getPhone() {
        return phone;
    }

    public String getEmail() {
        return email;
    }

    public boolean isPrimary() {
        return primary;
    }
}
