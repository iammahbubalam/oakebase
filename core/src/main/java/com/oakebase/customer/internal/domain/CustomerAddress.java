package com.oakebase.customer.internal.domain;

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

/** One of a customer's addresses. Same shape as {@code SupplierAddress} — see its javadoc. */
@Entity
@Table(name = "customer_address", schema = "customer")
public class CustomerAddress extends AuditableEntity {

    @Column(name = "customer_id", nullable = false, updatable = false)
    private UUID customerId;

    @Enumerated(EnumType.STRING)
    @Column(name = "address_type", nullable = false, length = 20)
    private AddressType addressType;

    @Embedded
    private Address address;

    @Column(name = "is_default", nullable = false)
    private boolean isDefault;

    protected CustomerAddress() {
    }

    private CustomerAddress(UUID customerId, AddressType addressType, Address address,
                            boolean isDefault) {
        this.customerId = Objects.requireNonNull(customerId, "customerId");
        apply(addressType, address, isDefault);
    }

    /** @param customerId a customer the caller has already confirmed belongs to their organization */
    public static CustomerAddress create(UUID customerId, AddressType addressType, Address address,
                                         boolean isDefault) {
        return new CustomerAddress(customerId, addressType, address, isDefault);
    }

    public void update(AddressType addressType, Address address, boolean isDefault) {
        apply(addressType, address, isDefault);
    }

    private void apply(AddressType addressType, Address address, boolean isDefault) {
        this.addressType = Objects.requireNonNull(addressType, "addressType");
        this.address = address == null ? Address.empty() : address;
        this.isDefault = isDefault;
    }

    public UUID getCustomerId() {
        return customerId;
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
