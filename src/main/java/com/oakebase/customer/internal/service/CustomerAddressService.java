package com.oakebase.customer.internal.service;

import com.oakebase.customer.api.view.CustomerAddressView;
import com.oakebase.customer.internal.domain.Customer;
import com.oakebase.customer.internal.domain.CustomerAddress;
import com.oakebase.customer.internal.persistence.CustomerAddressRepository;
import com.oakebase.customer.internal.service.command.CreateCustomerAddressCommand;
import com.oakebase.customer.internal.service.command.UpdateCustomerAddressCommand;
import com.oakebase.platform.api.error.DomainException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

import static com.oakebase.customer.internal.error.CustomerError.ADDRESS_NOT_FOUND;

/**
 * The transaction boundary for a customer's addresses. Guarded by {@code CUSTOMER.MANAGE}/
 * {@code CUSTOMER.READ} on the owning customer — see {@code CustomerPermission.MANAGE}'s javadoc.
 */
@Service
@Transactional(readOnly = true)
public class CustomerAddressService {

    private final CustomerService customers;
    private final CustomerAddressRepository addresses;

    CustomerAddressService(CustomerService customers, CustomerAddressRepository addresses) {
        this.customers = customers;
        this.addresses = addresses;
    }

    @Transactional
    public CustomerAddressView create(UUID customerId, CreateCustomerAddressCommand command) {
        Customer customer = customers.requireManageable(customerId);

        CustomerAddress address = CustomerAddress.create(customer.getId(), command.addressType(),
                command.address(), command.isDefault());

        return toView(addresses.save(address));
    }

    @Transactional
    public CustomerAddressView update(UUID customerId, UUID addressId, long expectedVersion,
                                      UpdateCustomerAddressCommand command) {
        customers.requireManageable(customerId);
        CustomerAddress address = require(customerId, addressId);
        address.requireVersion(expectedVersion);
        address.update(command.addressType(), command.address(), command.isDefault());
        addresses.flush();
        return toView(address);
    }

    @Transactional
    public void delete(UUID customerId, UUID addressId) {
        customers.requireManageable(customerId);
        CustomerAddress address = require(customerId, addressId);
        addresses.delete(address);
    }

    public List<CustomerAddressView> listFor(UUID customerId) {
        customers.requireReadable(customerId);
        return addresses.findByCustomerIdOrderByCreatedAtAsc(customerId).stream()
                .map(CustomerAddressService::toView)
                .toList();
    }

    private CustomerAddress require(UUID customerId, UUID addressId) {
        return addresses.findById(addressId)
                .filter(candidate -> candidate.getCustomerId().equals(customerId))
                .orElseThrow(() -> DomainException.notFound(
                        ADDRESS_NOT_FOUND, "customer address", addressId));
    }

    private static CustomerAddressView toView(CustomerAddress address) {
        return new CustomerAddressView(address.getId(), address.getCustomerId(),
                address.getAddressType(), address.getAddress(), address.isDefault(),
                address.getVersion());
    }
}
