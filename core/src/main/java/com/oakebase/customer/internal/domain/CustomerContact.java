package com.oakebase.customer.internal.domain;

import com.oakebase.platform.api.jpa.AuditableEntity;
import com.oakebase.shared.Text;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import java.util.Objects;
import java.util.UUID;

/** One of a customer's contacts. Same shape as {@code SupplierContact} — see its javadoc. */
@Entity
@Table(name = "customer_contact", schema = "customer")
public class CustomerContact extends AuditableEntity {

    @Column(name = "customer_id", nullable = false, updatable = false)
    private UUID customerId;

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

    protected CustomerContact() {
    }

    private CustomerContact(UUID customerId, String name, String designation, String phone,
                            String email, boolean primary) {
        this.customerId = Objects.requireNonNull(customerId, "customerId");
        apply(name, designation, phone, email, primary);
    }

    /** @param customerId a customer the caller has already confirmed belongs to their organization */
    public static CustomerContact create(UUID customerId, String name, String designation,
                                         String phone, String email, boolean primary) {
        return new CustomerContact(customerId, name, designation, phone, email, primary);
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

    public UUID getCustomerId() {
        return customerId;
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
