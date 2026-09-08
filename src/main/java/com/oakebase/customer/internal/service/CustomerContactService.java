package com.oakebase.customer.internal.service;

import com.oakebase.customer.api.view.CustomerContactView;
import com.oakebase.customer.internal.domain.Customer;
import com.oakebase.customer.internal.domain.CustomerContact;
import com.oakebase.customer.internal.persistence.CustomerContactRepository;
import com.oakebase.customer.internal.service.command.CreateCustomerContactCommand;
import com.oakebase.customer.internal.service.command.UpdateCustomerContactCommand;
import com.oakebase.platform.api.error.DomainException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

import static com.oakebase.customer.internal.error.CustomerError.CONTACT_NOT_FOUND;

/** Same shape as {@link CustomerAddressService} — see there. */
@Service
@Transactional(readOnly = true)
public class CustomerContactService {

    private final CustomerService customers;
    private final CustomerContactRepository contacts;

    CustomerContactService(CustomerService customers, CustomerContactRepository contacts) {
        this.customers = customers;
        this.contacts = contacts;
    }

    @Transactional
    public CustomerContactView create(UUID customerId, CreateCustomerContactCommand command) {
        Customer customer = customers.requireManageable(customerId);

        CustomerContact contact = CustomerContact.create(customer.getId(), command.name(),
                command.designation(), command.phone(), command.email(), command.primary());

        return toView(contacts.save(contact));
    }

    @Transactional
    public CustomerContactView update(UUID customerId, UUID contactId, long expectedVersion,
                                      UpdateCustomerContactCommand command) {
        customers.requireManageable(customerId);
        CustomerContact contact = require(customerId, contactId);
        contact.requireVersion(expectedVersion);
        contact.update(command.name(), command.designation(), command.phone(), command.email(),
                command.primary());
        contacts.flush();
        return toView(contact);
    }

    @Transactional
    public void delete(UUID customerId, UUID contactId) {
        customers.requireManageable(customerId);
        CustomerContact contact = require(customerId, contactId);
        contacts.delete(contact);
    }

    public List<CustomerContactView> listFor(UUID customerId) {
        customers.requireReadable(customerId);
        return contacts.findByCustomerIdOrderByCreatedAtAsc(customerId).stream()
                .map(CustomerContactService::toView)
                .toList();
    }

    private CustomerContact require(UUID customerId, UUID contactId) {
        return contacts.findById(contactId)
                .filter(candidate -> candidate.getCustomerId().equals(customerId))
                .orElseThrow(() -> DomainException.notFound(
                        CONTACT_NOT_FOUND, "customer contact", contactId));
    }

    private static CustomerContactView toView(CustomerContact contact) {
        return new CustomerContactView(contact.getId(), contact.getCustomerId(),
                contact.getName(), contact.getDesignation(), contact.getPhone(),
                contact.getEmail(), contact.isPrimary(), contact.getVersion());
    }
}
