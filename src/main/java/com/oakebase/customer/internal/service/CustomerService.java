package com.oakebase.customer.internal.service;

import com.oakebase.customer.api.query.CreditPolicyQuery;
import com.oakebase.customer.api.query.CustomerQuery;
import com.oakebase.customer.api.type.CustomerStage;
import com.oakebase.customer.api.view.CustomerView;
import com.oakebase.customer.internal.domain.Customer;
import com.oakebase.customer.internal.permission.CustomerPermission;
import com.oakebase.customer.internal.persistence.CustomerRepository;
import com.oakebase.customer.internal.service.command.CreateCustomerCommand;
import com.oakebase.customer.internal.service.command.UpdateCustomerCommand;
import com.oakebase.organization.api.query.OrganizationQuery;
import com.oakebase.platform.api.error.DomainException;
import com.oakebase.platform.api.security.AuthorizationService;
import com.oakebase.platform.api.security.ScopeRef;
import com.oakebase.shared.Code;
import com.oakebase.shared.LifecycleStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

import static com.oakebase.customer.internal.error.CustomerError.BIN_TAKEN;
import static com.oakebase.customer.internal.error.CustomerError.CODE_TAKEN;
import static com.oakebase.customer.internal.error.CustomerError.EXTERNAL_REFERENCE_TAKEN;
import static com.oakebase.customer.internal.error.CustomerError.NOT_FOUND;
import static com.oakebase.customer.internal.error.CustomerError.ORGANIZATION_INACTIVE;

/**
 * The transaction boundary for customers. Same shape as {@code SupplierService}, plus the four
 * stage-transition commands ({@link #qualify}/{@link #convert}/{@link #deactivate}/
 * {@link #reactivate}) — see {@code Customer}'s javadoc for the transition table.
 */
@Service
@Transactional(readOnly = true)
public class CustomerService implements CustomerQuery, CreditPolicyQuery {

    private final AuthorizationService authorization;
    private final CustomerRepository customers;
    private final OrganizationQuery organizations;

    CustomerService(CustomerRepository customers, OrganizationQuery organizations,
                    AuthorizationService authorization) {
        this.authorization = authorization;
        this.customers = customers;
        this.organizations = organizations;
    }

    /**
     * Loads and authorizes in one step — see {@code SupplierService.requireReadable}'s javadoc for
     * the full reasoning; identical here.
     *
     * <p>Package-private, not {@code private}: {@code CustomerAddressService},
     * {@code CustomerContactService} and {@code CustomerInteractionService} reuse this exact check.
     */
    Customer requireReadable(UUID customerId) {
        Customer customer = customers.findById(customerId)
                .orElseThrow(() -> DomainException.notFound(NOT_FOUND, "customer", customerId));
        if (!authorization.has(CustomerPermission.READ,
                ScopeRef.organization(customer.getOrganizationId()))) {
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

    @Transactional
    public CustomerView create(CreateCustomerCommand command) {
        authorization.require(CustomerPermission.MANAGE,
                ScopeRef.organization(command.organizationId()));
        requireActiveOrganization(command.organizationId());
        requireCodeAvailable(command.organizationId(), command.code());
        requireBinAvailable(command.organizationId(), command.bin());
        requireExternalReferenceAvailable(command.organizationId(), command.externalReference());

        Customer customer = Customer.create(command.organizationId(), command.code(),
                command.name(), command.legalName(), command.bin(), command.stage(),
                command.source(), command.externalReference(), command.category(),
                command.assignedTo(), command.creditLimit(), command.paymentTermsDays(),
                command.notes());

        return toView(customers.save(customer));
    }

    /**
     * @param expectedVersion the version the caller's {@code If-Match} named, compared inside the
     *                        writing transaction — see {@code WarehouseService.update}.
     */
    @Transactional
    public CustomerView update(UUID id, long expectedVersion, UpdateCustomerCommand command) {
        Customer customer = requireManageable(id);
        customer.requireVersion(expectedVersion);

        if (!Objects.equals(command.bin(), customer.getBin())) {
            requireBinAvailable(customer.getOrganizationId(), command.bin());
        }
        if (!Objects.equals(command.externalReference(), customer.getExternalReference())) {
            requireExternalReferenceAvailable(customer.getOrganizationId(),
                    command.externalReference());
        }

        customer.update(command.name(), command.legalName(), command.bin(), command.source(),
                command.externalReference(), command.category(), command.assignedTo(),
                command.creditLimit(), command.paymentTermsDays(), command.notes());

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
    public List<CustomerView> listFor(UUID organizationId, CustomerStage stage) {
        if (!authorization.has(CustomerPermission.READ, ScopeRef.organization(organizationId))) {
            return List.of();
        }
        List<Customer> found = stage == null
                ? customers.findByOrganizationIdOrderByCodeAsc(organizationId)
                : customers.findByOrganizationIdAndStageOrderByCodeAsc(organizationId, stage);
        return found.stream().map(CustomerService::toView).toList();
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

    // ---------------------------------------------------------------- helpers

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
                customer.getAssignedTo(),
                customer.getCreditLimit(),
                customer.getPaymentTermsDays(),
                customer.getNotes(),
                customer.getStatus(),
                customer.getVersion());
    }
}
