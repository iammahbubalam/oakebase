package com.oakebase.supplier.internal.domain;

import com.oakebase.platform.api.jpa.AuditableEntity;
import com.oakebase.shared.Address;
import com.oakebase.shared.AddressType;
import jakarta.persistence.Column;
import jakarta.persistence.EnumType;
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import java.util.Objects;
import java.util.UUID;

/**
 * One of a supplier's addresses. Own identity, unlike a role or a UoM conversion: a supplier can
 * hold two shipping addresses, and an administrator edits or deletes one specific one by its own
 * id. Genuinely updated in place, so — like {@code PriceList} — this carries a real
 * {@code @Version} and audit trail rather than being create/delete-only.
 *
 * <p>No lifecycle of its own: extends {@link AuditableEntity}, not {@code LifecycleEntity}. A wrong
 * address is deleted, not archived.
 */
@Entity
@Table(name = "supplier_address", schema = "supplier")
public class SupplierAddress extends AuditableEntity {

    @Column(name = "supplier_id", nullable = false, updatable = false)
    private UUID supplierId;

    @Enumerated(EnumType.STRING)
    @Column(name = "address_type", nullable = false, length = 20)
    private AddressType addressType;

    @Embedded
    private Address address;

    @Column(name = "is_default", nullable = false)
    private boolean isDefault;

    protected SupplierAddress() {
    }

    private SupplierAddress(UUID supplierId, AddressType addressType, Address address,
                            boolean isDefault) {
        this.supplierId = Objects.requireNonNull(supplierId, "supplierId");
        apply(addressType, address, isDefault);
    }

    /** @param supplierId a supplier the caller has already confirmed belongs to their organization */
    public static SupplierAddress create(UUID supplierId, AddressType addressType, Address address,
                                         boolean isDefault) {
        return new SupplierAddress(supplierId, addressType, address, isDefault);
    }

    public void update(AddressType addressType, Address address, boolean isDefault) {
        apply(addressType, address, isDefault);
    }

    private void apply(AddressType addressType, Address address, boolean isDefault) {
        this.addressType = Objects.requireNonNull(addressType, "addressType");
        this.address = address == null ? Address.empty() : address;
        this.isDefault = isDefault;
    }

    public UUID getSupplierId() {
        return supplierId;
    }

    public AddressType getAddressType() {
        return addressType;
    }

    public Address getAddress() {
        return address;
    }

    public boolean isDefault() {
        return isDefault;
    }
}
