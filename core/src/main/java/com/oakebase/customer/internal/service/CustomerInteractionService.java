package com.oakebase.customer.internal.service;

import com.oakebase.customer.api.view.CustomerInteractionView;
import com.oakebase.customer.internal.domain.Customer;
import com.oakebase.customer.internal.domain.CustomerInteraction;
import com.oakebase.customer.internal.persistence.CustomerInteractionRepository;
import com.oakebase.customer.internal.service.command.CreateCustomerInteractionCommand;
import com.oakebase.customer.internal.service.command.UpdateCustomerInteractionCommand;
import com.oakebase.platform.api.error.DomainException;
import com.oakebase.platform.api.idempotency.IdempotencyGuard;
import com.oakebase.platform.api.idempotency.IdempotentResult;
import com.oakebase.platform.api.security.AuthorizationService;
import com.oakebase.platform.api.web.Cursor;
import com.oakebase.platform.api.web.CursorPage;
import org.jspecify.annotations.Nullable;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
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

    private final AuthorizationService authorization;

    private final IdempotencyGuard idempotency;

    CustomerInteractionService(CustomerService customers,
                               CustomerInteractionRepository interactions,
                               AuthorizationService authorization,
                               IdempotencyGuard idempotency) {
        this.idempotency = idempotency;
        this.authorization = authorization;
        this.customers = customers;
        this.interactions = interactions;
    }

    /**
     * {@link #create} accepting an optional {@code Idempotency-Key} (core plan 19e): with a key, a
     * retry returns the first call's stored response instead of creating a duplicate; without one,
     * exactly {@link #create}. The parent id is part of the stored request, so the same key sent
     * for a different parent is a conflict, not a replay.
     */
    @Transactional
    public IdempotentResult<CustomerInteractionView> create(@Nullable String idempotencyKey, UUID customerId, CreateCustomerInteractionCommand command) {
        return idempotency.executeOptional("customer.interaction.create", idempotencyKey, authorization.current().id(),
                Map.of("customerId", customerId, "command", command), 201, CustomerInteractionView.class,
                () -> create(customerId, command));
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
    public CursorPage<CustomerInteractionView> listFor(UUID customerId, String cursor, int limit) {
        customers.requireReadable(customerId);
        int size = Cursor.limit(limit);
        List<String> after = Cursor.decode(cursor, "customer-interactions", 2);
        List<CustomerInteraction> fetched = after == null
                ? interactions.firstPage(customerId, Limit.of(size + 1))
                : interactions.pageAfter(customerId, Cursor.instant(after.get(0)), Cursor.uuid(after.get(1)),
                        Limit.of(size + 1));
        return CursorPage.of(fetched, size, CustomerInteractionService::toView,
                last -> Cursor.encode("customer-interactions", last.getOccurredAt(), last.getId()));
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
