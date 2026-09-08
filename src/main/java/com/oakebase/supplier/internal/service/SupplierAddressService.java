package com.oakebase.supplier.internal.service;

import com.oakebase.platform.api.error.DomainException;
import com.oakebase.supplier.api.view.SupplierAddressView;
import com.oakebase.supplier.internal.domain.Supplier;
import com.oakebase.supplier.internal.domain.SupplierAddress;
import com.oakebase.supplier.internal.persistence.SupplierAddressRepository;
import com.oakebase.supplier.internal.service.command.CreateSupplierAddressCommand;
import com.oakebase.supplier.internal.service.command.UpdateSupplierAddressCommand;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

import static com.oakebase.supplier.internal.error.SupplierError.ADDRESS_NOT_FOUND;

/**
 * The transaction boundary for a supplier's addresses. Guarded by {@code SUPPLIER.MANAGE}/
 * {@code SUPPLIER.READ} on the owning supplier — see {@code SupplierPermission.MANAGE}'s javadoc:
 * managing addresses is part of managing the supplier, not a permission of its own.
 */
@Service
@Transactional(readOnly = true)
public class SupplierAddressService {

    private final SupplierService suppliers;
    private final SupplierAddressRepository addresses;

    SupplierAddressService(SupplierService suppliers, SupplierAddressRepository addresses) {
        this.suppliers = suppliers;
        this.addresses = addresses;
    }

    @Transactional
    public SupplierAddressView create(UUID supplierId, CreateSupplierAddressCommand command) {
        Supplier supplier = suppliers.requireManageable(supplierId);

        SupplierAddress address = SupplierAddress.create(supplier.getId(), command.addressType(),
                command.address(), command.isDefault());

        return toView(addresses.save(address));
    }

    /**
     * @param expectedVersion the version the caller's {@code If-Match} named, compared inside the
     *                        writing transaction — see {@code WarehouseService.update}.
     */
    @Transactional
    public SupplierAddressView update(UUID supplierId, UUID addressId, long expectedVersion,
                                      UpdateSupplierAddressCommand command) {
        suppliers.requireManageable(supplierId);
        SupplierAddress address = require(supplierId, addressId);
        address.requireVersion(expectedVersion);
        address.update(command.addressType(), command.address(), command.isDefault());
        addresses.flush();
        return toView(address);
    }

    @Transactional
    public void delete(UUID supplierId, UUID addressId) {
        suppliers.requireManageable(supplierId);
        SupplierAddress address = require(supplierId, addressId);
        addresses.delete(address);
    }

    public List<SupplierAddressView> listFor(UUID supplierId) {
        suppliers.requireReadable(supplierId);
        return addresses.findBySupplierIdOrderByCreatedAtAsc(supplierId).stream()
                .map(SupplierAddressService::toView)
                .toList();
    }

    private SupplierAddress require(UUID supplierId, UUID addressId) {
        return addresses.findById(addressId)
                .filter(candidate -> candidate.getSupplierId().equals(supplierId))
                .orElseThrow(() -> DomainException.notFound(
                        ADDRESS_NOT_FOUND, "supplier address", addressId));
    }

    private static SupplierAddressView toView(SupplierAddress address) {
        return new SupplierAddressView(address.getId(), address.getSupplierId(),
                address.getAddressType(), address.getAddress(), address.isDefault(),
                address.getVersion());
    }
}
