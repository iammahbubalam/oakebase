package com.oakebase.customer.internal.service;

import com.oakebase.customer.api.command.CustomerRegistration;
import com.oakebase.customer.api.query.CreditPolicyQuery;
import com.oakebase.customer.api.query.CustomerQuery;
import com.oakebase.customer.api.type.CustomerSource;
import com.oakebase.customer.api.type.CustomerStage;
import com.oakebase.customer.api.type.PriceCategory;
import com.oakebase.customer.api.view.DeliveryPointView;
import com.oakebase.customer.api.view.CustomerSummary;
import com.oakebase.customer.api.view.CustomerView;
import com.oakebase.customer.internal.domain.CustomerAddress;
import com.oakebase.customer.internal.domain.DeliveryPointChoice;
import com.oakebase.customer.internal.domain.GeoPoint;
import com.oakebase.customer.internal.persistence.CustomerAddressRepository;
import com.oakebase.customer.internal.domain.Customer;
import com.oakebase.customer.internal.domain.PhoneNumber;
import com.oakebase.customer.internal.permission.CustomerPermission;
import com.oakebase.customer.internal.persistence.CustomerRepository;
import com.oakebase.customer.internal.service.command.CreateCustomerCommand;
import com.oakebase.customer.internal.service.command.UpdateCustomerCommand;
import com.oakebase.organization.api.query.OrganizationQuery;
import com.oakebase.platform.api.audit.AuditLog;
import com.oakebase.platform.api.error.DomainException;
import com.oakebase.platform.api.idempotency.IdempotencyGuard;
import com.oakebase.platform.api.idempotency.IdempotentResult;
import com.oakebase.platform.api.security.AuthorizationService;
import com.oakebase.platform.api.security.ScopeRef;
import com.oakebase.platform.api.sequence.SequenceRef;
import com.oakebase.platform.api.sequence.SequenceService;
import com.oakebase.platform.api.web.Cursor;
import com.oakebase.platform.api.web.CursorPage;
import com.oakebase.platform.api.web.SearchText;
import com.oakebase.shared.Code;
import com.oakebase.shared.LifecycleStatus;
import com.oakebase.shared.Text;
import org.jspecify.annotations.Nullable;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import static com.oakebase.customer.internal.error.CustomerError.BIN_TAKEN;
import static com.oakebase.customer.internal.error.CustomerError.CODE_TAKEN;
import static com.oakebase.customer.internal.error.CustomerError.EXTERNAL_REFERENCE_TAKEN;
import static com.oakebase.customer.internal.error.CustomerError.NOT_FOUND;
import static com.oakebase.customer.internal.error.CustomerError.ORGANIZATION_INACTIVE;
import static com.oakebase.customer.internal.error.CustomerError.PHONE_TAKEN;

/**
 * The transaction boundary for customers. Same shape as {@code SupplierService}, plus the four
 * stage-transition commands ({@link #qualify}/{@link #convert}/{@link #deactivate}/
 * {@link #reactivate}) — see {@code Customer}'s javadoc for the transition table.
 */
@Service
@Transactional(readOnly = true)
public class CustomerService implements CustomerQuery, CreditPolicyQuery, CustomerRegistration {

    private final AuthorizationService authorization;
    private final AuditLog audit;
    private final CustomerRepository customers;
    private final OrganizationQuery organizations;
    private final SequenceService sequences;

    private final IdempotencyGuard idempotency;
    private final CustomerAddressRepository addresses;

    CustomerService(CustomerRepository customers, CustomerAddressRepository addresses, OrganizationQuery organizations,
                    AuthorizationService authorization, AuditLog audit, SequenceService sequences,
                    IdempotencyGuard idempotency) {
        this.idempotency = idempotency;
        this.addresses = addresses;
        this.authorization = authorization;
        this.audit = audit;
        this.customers = customers;
        this.organizations = organizations;
        this.sequences = sequences;
    }

    /**
     * Loads and authorizes in one step — see {@code SupplierService.requireReadable}'s javadoc for
     * the full reasoning; identical here, including auditing the denial (same defect class found
     * and fixed there by the definition-of-done audit, 2026-09-08 — fixed here in the same pass
     * rather than waiting for a separate finding, since it is the same copy-pasted method).
     *
     * <p>Package-private, not {@code private}: {@code CustomerAddressService},
     * {@code CustomerContactService} and {@code CustomerInteractionService} reuse this exact check.
     */
    Customer requireReadable(UUID customerId) {
        Customer customer = customers.findById(customerId)
                .orElseThrow(() -> DomainException.notFound(NOT_FOUND, "customer", customerId));
        if (!authorization.has(CustomerPermission.READ,
                ScopeRef.organization(customer.getOrganizationId()))) {
            audit.record("SECURITY.PERMISSION_DENIED", "SCOPE", customerId,
                    Map.of("permission", CustomerPermission.READ.code(),
                            "scopeType", "ORGANIZATION",
                            "principal", authorization.current().id().toString()));
            throw DomainException.notFound(NOT_FOUND, "customer", customerId);
        }
        return customer;
    }

    /** Package-private for the same reason as {@link #requireReadable} — see there. */
    Customer requireManageable(UUID customerId) {
        Customer customer = requireReadable(customerId);
        authorization.require(CustomerPermission.MANAGE,
                ScopeRef.organization(customer.getOrganizationId()));
        return customer;
    }

    // ---------------------------------------------------------------- commands

    /**
     * {@link #create} accepting an optional {@code Idempotency-Key} (core plan 19e): with a key, a
     * retry returns the first call's stored response instead of creating a duplicate or answering
     * that the code is taken; without one, exactly {@link #create}.
     */
    @Transactional
    public IdempotentResult<CustomerView> create(@Nullable String idempotencyKey, CreateCustomerCommand command) {
        return idempotency.executeOptional("customer.customer.create", idempotencyKey, authorization.current().id(),
                command, 201, CustomerView.class, () -> create(command));
    }

    @Transactional
    public CustomerView create(CreateCustomerCommand command) {
        authorization.require(CustomerPermission.MANAGE,
                ScopeRef.organization(command.organizationId()));
        requireActiveOrganization(command.organizationId());
        requireCodeAvailable(command.organizationId(), command.code());
        // Normalised once, here, and used for both the availability checks and the aggregate call
        // below — checking the raw value would let leading/trailing whitespace slip past this
        // check and still collide with an existing row once Customer.apply trims it, surfacing as
        // a generic constraint-violation 409 instead of CUSTOMER.BIN_TAKEN/EXTERNAL_REFERENCE_TAKEN.
        // Found by the definition-of-done audit, 2026-09-08.
        String bin = Text.trimToNull(command.bin());
        String externalReference = Text.trimToNull(command.externalReference());
        String phone = PhoneNumber.normalize(command.phone());
        requireBinAvailable(command.organizationId(), bin);
        requireExternalReferenceAvailable(command.organizationId(), externalReference);
        requirePhoneAvailable(command.organizationId(), phone);

        Customer customer = Customer.create(command.organizationId(), command.code(),
                command.name(), command.legalName(), bin, command.stage(),
                command.source(), externalReference, command.category(), phone,
                command.priceCategory(), command.assignedTo(), command.creditLimit(),
                command.paymentTermsDays(), command.notes());

        return toView(customers.save(customer));
    }

    /**
     * @param expectedVersion the version the caller's {@code If-Match} named, compared inside the
     *                        writing transaction — see {@code LocationService.update}.
     */
    @Transactional
    public CustomerView update(UUID id, long expectedVersion, UpdateCustomerCommand command) {
        Customer customer = requireManageable(id);
        customer.requireVersion(expectedVersion);

        // Normalised before the comparisons and the checks, same reasoning as create() above.
        String bin = Text.trimToNull(command.bin());
        String externalReference = Text.trimToNull(command.externalReference());

        if (!Objects.equals(bin, customer.getBin())) {
            requireBinAvailable(customer.getOrganizationId(), bin);
        }
        if (!Objects.equals(externalReference, customer.getExternalReference())) {
            requireExternalReferenceAvailable(customer.getOrganizationId(), externalReference);
        }
        String phone = PhoneNumber.normalize(command.phone());
        if (!Objects.equals(phone, customer.getPhone())) {
            requirePhoneAvailable(customer.getOrganizationId(), phone);
        }

        customer.update(command.name(), command.legalName(), bin, command.source(),
                externalReference, command.category(), phone, command.priceCategory(),
                command.assignedTo(), command.creditLimit(), command.paymentTermsDays(),
                command.notes());

        customers.flush();
        return toView(customer);
    }

    @Transactional
    public CustomerView archive(UUID id) {
        Customer customer = requireManageable(id);
        customer.archive();
        customers.flush();
        return toView(customer);
    }

    @Transactional
    public CustomerView activate(UUID id) {
        Customer customer = requireManageable(id);
        requireActiveOrganization(customer.getOrganizationId());
        // Archiving released the number; someone may have taken it since.
        if (!customer.isActive()) {
            requirePhoneAvailable(customer.getOrganizationId(), customer.getPhone());
        }
        customer.activate();
        customers.flush();
        return toView(customer);
    }

    @Transactional
    public CustomerView qualify(UUID id) {
        Customer customer = requireManageable(id);
        customer.qualify();
        customers.flush();
        return toView(customer);
    }

    @Transactional
    public CustomerView convert(UUID id) {
        Customer customer = requireManageable(id);
        customer.convert();
        customers.flush();
        return toView(customer);
    }

    @Transactional
    public CustomerView deactivate(UUID id) {
        Customer customer = requireManageable(id);
        customer.deactivate();
        customers.flush();
        return toView(customer);
    }

    @Transactional
    public CustomerView reactivate(UUID id) {
        Customer customer = requireManageable(id);
        customer.reactivate();
        customers.flush();
        return toView(customer);
    }

    // ---------------------------------------------------------------- queries

    /** Same reasoning as {@code CategoryService.listFor}: all-or-nothing, one shared scope. */
    @Transactional(readOnly = true)
    public CursorPage<CustomerView> listFor(UUID organizationId, CustomerStage stage, String q, String cursor,
                                            int limit) {
        if (!authorization.has(CustomerPermission.READ, ScopeRef.organization(organizationId))) {
            return CursorPage.empty();
        }
        int size = Cursor.limit(limit);
        List<String> after = Cursor.decode(cursor, "customers", 2);
        String search = SearchText.normalize(q);
        List<Customer> fetched = search != null
                ? customers.search(organizationId, stage == null ? null : stage.name(), SearchText.prefix(search),
                        SearchText.contains(search), after == null ? null : Cursor.key(after.get(0), Code::of).value(),
                        after == null ? null : Cursor.uuid(after.get(1)), size + 1)
                : customers.page(organizationId, stage,
                        after == null ? null : Cursor.key(after.get(0), Code::of),
                        after == null ? null : Cursor.uuid(after.get(1)), Limit.of(size + 1));
        return CursorPage.of(fetched, size, CustomerService::toView,
                last -> Cursor.encode("customers", last.getCode(), last.getId()));
    }

    public CustomerView getById(UUID id) {
        return toView(requireReadable(id));
    }

    @Override
    public Optional<CustomerView> findById(UUID id) {
        return customers.findById(id).map(CustomerService::toView);
    }

    @Override
    public boolean existsAndActive(UUID id) {
        return customers.existsByIdAndStatus(id, LifecycleStatus.ACTIVE);
    }

    @Override
    public Optional<UUID> organizationOf(UUID customerId) {
        return customers.findOrganizationIdById(customerId);
    }

    @Override
    public Optional<BigDecimal> creditLimitOf(UUID customerId) {
        if (!existsAndActive(customerId)) {
            return Optional.empty();
        }
        return customers.findCreditLimitById(customerId).filter(Objects::nonNull);
    }

    /**
     * The counter's lookup: this organization's live customer with this phone number. A caller who
     * cannot read the organization's customers gets {@code CUSTOMER.NOT_FOUND} — the same answer as
     * a number nobody has (rule 16), so the lookup reveals neither the organization nor the number.
     */
    public CustomerView lookupByPhone(UUID organizationId, String phone) {
        if (!authorization.has(CustomerPermission.READ, ScopeRef.organization(organizationId))) {
            throw DomainException.notFound(NOT_FOUND, "customer with phone", phone);
        }
        return findByPhone(organizationId, phone)
                .orElseThrow(() -> DomainException.notFound(NOT_FOUND, "customer with phone", phone));
    }

    @Override
    public Optional<CustomerView> findByPhone(UUID organizationId, String phone) {
        String normalized = PhoneNumber.normalize(phone);
        if (normalized == null) {
            return Optional.empty();
        }
        return customers.findByOrganizationIdAndPhoneAndStatus(organizationId, normalized, LifecycleStatus.ACTIVE)
                .map(CustomerService::toView);
    }

    @Override
    @Transactional
    public CustomerView registerAtCounter(UUID organizationId, String name, String phone,
                                          PriceCategory priceCategory) {
        String normalized = PhoneNumber.normalize(phone);
        // Generated codes share the organization's code space with hand-typed ones; skip any number
        // someone already used by hand, rather than failing every counter sale from then on.
        Code code;
        do {
            code = Code.of(sequences.next(SequenceRef.of(organizationId, "CUSTOMER", "C-")));
        } while (customers.existsByOrganizationIdAndCode(organizationId, code));
        return create(new CreateCustomerCommand(organizationId, code, name, null, null,
                CustomerStage.CUSTOMER, CustomerSource.WALK_IN, null, null, normalized, priceCategory,
                null, null, null, null));
    }

    // ---------------------------------------------------------------- helpers

    private void requirePhoneAvailable(UUID organizationId, String phone) {
        if (phone == null) {
            return;
        }
        if (customers.findByOrganizationIdAndPhoneAndStatus(organizationId, phone, LifecycleStatus.ACTIVE).isPresent()) {
            throw DomainException.conflict(PHONE_TAKEN,
                    "phone " + phone + " already belongs to another customer in this organization",
                    Map.of("phone", phone));
        }
    }

    private void requireActiveOrganization(UUID organizationId) {
        if (!organizations.existsAndActive(organizationId)) {
            throw DomainException.conflict(ORGANIZATION_INACTIVE,
                    "organization " + organizationId + " does not exist or is archived",
                    Map.of("organizationId", organizationId.toString()));
        }
    }

    private void requireCodeAvailable(UUID organizationId, Code code) {
        if (customers.existsByOrganizationIdAndCode(organizationId, code)) {
            throw DomainException.conflict(CODE_TAKEN,
                    "customer code " + code + " is already used in this organization",
                    Map.of("code", code.value()));
        }
    }

    private void requireBinAvailable(UUID organizationId, String bin) {
        if (bin == null) {
            return;
        }
        if (customers.existsByOrganizationIdAndBin(organizationId, bin)) {
            throw DomainException.conflict(BIN_TAKEN,
                    "BIN " + bin + " is already used in this organization",
                    Map.of("bin", bin));
        }
    }

    private void requireExternalReferenceAvailable(UUID organizationId, String externalReference) {
        if (externalReference == null) {
            return;
        }
        if (customers.existsByOrganizationIdAndExternalReference(organizationId, externalReference)) {
            throw DomainException.conflict(EXTERNAL_REFERENCE_TAKEN,
                    "external reference " + externalReference + " is already used in this organization",
                    Map.of("externalReference", externalReference));
        }
    }

    private static CustomerView toView(Customer customer) {
        return new CustomerView(
                customer.getId(),
                customer.getOrganizationId(),
                customer.getCode(),
                customer.getName(),
                customer.getLegalName(),
                customer.getBin(),
                customer.getStage(),
                customer.getConvertedAt(),
                customer.getSource(),
                customer.getExternalReference(),
                customer.getCategory(),
                customer.getPhone(),
                customer.getPriceCategory(),
                customer.getAssignedTo(),
                customer.getCreditLimit(),
                customer.getPaymentTermsDays(),
                customer.getNotes(),
                customer.getStatus(),
                customer.getVersion());
    }

    @Override
    @Transactional(readOnly = true)
    public Map<UUID, CustomerSummary> summariesOf(Collection<UUID> ids) {
        if (ids.isEmpty()) {
            return Map.of();
        }
        return customers.summariesByIdIn(Set.copyOf(ids)).stream()
                .collect(Collectors.toMap(CustomerSummary::id, summary -> summary));
    }

    @Override
    @Transactional(readOnly = true)
    public Map<UUID, DeliveryPointView> deliveryPointsOf(Collection<UUID> customerIds) {
        if (customerIds.isEmpty()) {
            return Map.of();
        }
        Map<UUID, List<CustomerAddress>> byCustomer = addresses.findPlacedByCustomerIdIn(Set.copyOf(customerIds))
                .stream().collect(Collectors.groupingBy(CustomerAddress::getCustomerId));
        Map<UUID, DeliveryPointView> points = new HashMap<>();
        byCustomer.forEach((customerId, placed) -> DeliveryPointChoice.best(placed).ifPresent(address -> {
            GeoPoint point = Objects.requireNonNull(address.getPoint());
            points.put(customerId, new DeliveryPointView(point.latitude(), point.longitude()));
        }));
        return points;
    }
}
