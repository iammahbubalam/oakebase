package com.oakebase.customer.internal.service;

import com.oakebase.customer.api.view.CustomerInteractionView;
import com.oakebase.customer.internal.domain.Customer;
import com.oakebase.customer.internal.domain.CustomerInteraction;
import com.oakebase.customer.internal.persistence.CustomerInteractionRepository;
import com.oakebase.customer.internal.service.command.CreateCustomerInteractionCommand;
import com.oakebase.customer.internal.service.command.UpdateCustomerInteractionCommand;
import com.oakebase.platform.api.error.DomainException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

import static com.oakebase.customer.internal.error.CustomerError.INTERACTION_NOT_FOUND;

/**
 * The transaction boundary for a customer's interaction log — the relationship's history: a visit,
 * a call, an email, a meeting. Guarded by {@code CUSTOMER.MANAGE}/{@code CUSTOMER.READ} on the
 * owning customer, same shape as {@link CustomerAddressService}.
 */
@Service
@Transactional(readOnly = true)
public class CustomerInteractionService {

    private final CustomerService customers;
    private final CustomerInteractionRepository interactions;

    CustomerInteractionService(CustomerService customers,
                               CustomerInteractionRepository interactions) {
        this.customers = customers;
        this.interactions = interactions;
    }

    @Transactional
    public CustomerInteractionView create(UUID customerId, CreateCustomerInteractionCommand command) {
        Customer customer = customers.requireManageable(customerId);

        CustomerInteraction interaction = CustomerInteraction.create(customer.getId(),
                command.interactionType(), command.occurredAt(), command.notes());

        return toView(interactions.save(interaction));
    }

    @Transactional
    public CustomerInteractionView update(UUID customerId, UUID interactionId, long expectedVersion,
                                          UpdateCustomerInteractionCommand command) {
        customers.requireManageable(customerId);
        CustomerInteraction interaction = require(customerId, interactionId);
        interaction.requireVersion(expectedVersion);
        interaction.update(command.interactionType(), command.occurredAt(), command.notes());
        interactions.flush();
        return toView(interaction);
    }

    @Transactional
    public void delete(UUID customerId, UUID interactionId) {
        customers.requireManageable(customerId);
        CustomerInteraction interaction = require(customerId, interactionId);
        interactions.delete(interaction);
    }

    /** Most recent first — the natural order for a relationship timeline. */
    public List<CustomerInteractionView> listFor(UUID customerId) {
        customers.requireReadable(customerId);
        return interactions.findByCustomerIdOrderByOccurredAtDesc(customerId).stream()
                .map(CustomerInteractionService::toView)
                .toList();
    }

    private CustomerInteraction require(UUID customerId, UUID interactionId) {
        return interactions.findById(interactionId)
                .filter(candidate -> candidate.getCustomerId().equals(customerId))
                .orElseThrow(() -> DomainException.notFound(
                        INTERACTION_NOT_FOUND, "customer interaction", interactionId));
    }

    private static CustomerInteractionView toView(CustomerInteraction interaction) {
        return new CustomerInteractionView(interaction.getId(), interaction.getCustomerId(),
                interaction.getInteractionType(), interaction.getOccurredAt(),
                interaction.getNotes(), interaction.getVersion());
    }
}
