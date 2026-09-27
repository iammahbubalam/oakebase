package com.oakebase.supplier.internal.service;

import com.oakebase.platform.api.error.DomainException;
import com.oakebase.platform.api.idempotency.IdempotencyGuard;
import com.oakebase.platform.api.idempotency.IdempotentResult;
import com.oakebase.platform.api.security.AuthorizationService;
import com.oakebase.supplier.api.view.SupplierContactView;
import com.oakebase.supplier.internal.domain.Supplier;
import com.oakebase.supplier.internal.domain.SupplierContact;
import com.oakebase.supplier.internal.persistence.SupplierContactRepository;
import com.oakebase.supplier.internal.service.command.CreateSupplierContactCommand;
import com.oakebase.supplier.internal.service.command.UpdateSupplierContactCommand;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.oakebase.supplier.internal.error.SupplierError.CONTACT_NOT_FOUND;

/** Same shape as {@link SupplierAddressService} — see there. */
@Service
@Transactional(readOnly = true)
public class SupplierContactService {

    private final SupplierService suppliers;
    private final SupplierContactRepository contacts;

    private final AuthorizationService authorization;

    private final IdempotencyGuard idempotency;

    SupplierContactService(SupplierService suppliers, SupplierContactRepository contacts,
                           AuthorizationService authorization,
                           IdempotencyGuard idempotency) {
        this.idempotency = idempotency;
        this.authorization = authorization;
        this.suppliers = suppliers;
        this.contacts = contacts;
    }

    /**
     * {@link #create} accepting an optional {@code Idempotency-Key} (core plan 19e): with a key, a
     * retry returns the first call's stored response instead of creating a duplicate; without one,
     * exactly {@link #create}. The parent id is part of the stored request, so the same key sent
     * for a different parent is a conflict, not a replay.
     */
    @Transactional
    public IdempotentResult<SupplierContactView> create(@Nullable String idempotencyKey, UUID supplierId, CreateSupplierContactCommand command) {
        return idempotency.executeOptional("supplier.contact.create", idempotencyKey, authorization.current().id(),
                Map.of("supplierId", supplierId, "command", command), 201, SupplierContactView.class,
                () -> create(supplierId, command));
    }

    @Transactional
    public SupplierContactView create(UUID supplierId, CreateSupplierContactCommand command) {
        Supplier supplier = suppliers.requireManageable(supplierId);

        SupplierContact contact = SupplierContact.create(supplier.getId(), command.name(),
                command.designation(), command.phone(), command.email(), command.primary());

        return toView(contacts.save(contact));
    }

    @Transactional
    public SupplierContactView update(UUID supplierId, UUID contactId, long expectedVersion,
                                      UpdateSupplierContactCommand command) {
        suppliers.requireManageable(supplierId);
        SupplierContact contact = require(supplierId, contactId);
        contact.requireVersion(expectedVersion);
        contact.update(command.name(), command.designation(), command.phone(), command.email(),
                command.primary());
        contacts.flush();
        return toView(contact);
    }

    @Transactional
    public void delete(UUID supplierId, UUID contactId) {
        suppliers.requireManageable(supplierId);
        SupplierContact contact = require(supplierId, contactId);
        contacts.delete(contact);
    }

    public List<SupplierContactView> listFor(UUID supplierId) {
        suppliers.requireReadable(supplierId);
        return contacts.findBySupplierIdOrderByCreatedAtAsc(supplierId).stream()
                .map(SupplierContactService::toView)
                .toList();
    }

    private SupplierContact require(UUID supplierId, UUID contactId) {
        return contacts.findById(contactId)
                .filter(candidate -> candidate.getSupplierId().equals(supplierId))
                .orElseThrow(() -> DomainException.notFound(
                        CONTACT_NOT_FOUND, "supplier contact", contactId));
    }

    private static SupplierContactView toView(SupplierContact contact) {
        return new SupplierContactView(contact.getId(), contact.getSupplierId(),
                contact.getName(), contact.getDesignation(), contact.getPhone(),
                contact.getEmail(), contact.isPrimary(), contact.getVersion());
    }
}
