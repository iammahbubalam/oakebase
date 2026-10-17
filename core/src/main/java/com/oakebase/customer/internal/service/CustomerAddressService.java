package com.oakebase.customer.internal.service;

import com.oakebase.customer.api.view.CustomerAddressView;
import com.oakebase.customer.api.view.GeoPointView;
import com.oakebase.customer.internal.domain.Customer;
import com.oakebase.customer.internal.domain.CustomerAddress;
import com.oakebase.customer.internal.domain.GeoPoint;
import com.oakebase.customer.internal.permission.CustomerPermission;
import com.oakebase.customer.internal.persistence.CustomerAddressRepository;
import com.oakebase.customer.internal.service.command.CreateCustomerAddressCommand;
import com.oakebase.customer.internal.service.command.SetAddressPointCommand;
import com.oakebase.customer.internal.service.command.UpdateCustomerAddressCommand;
import com.oakebase.platform.api.audit.AuditLog;
import com.oakebase.platform.api.error.DomainException;
import com.oakebase.platform.api.idempotency.IdempotencyGuard;
import com.oakebase.platform.api.idempotency.IdempotentResult;
import com.oakebase.platform.api.security.AuthorizationService;
import com.oakebase.platform.api.security.ScopeRef;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.oakebase.customer.internal.error.CustomerError.ADDRESS_NOT_FOUND;

/**
 * The transaction boundary for a customer's addresses. Guarded by {@code CUSTOMER.MANAGE}/
 * {@code CUSTOMER.READ} on the owning customer — see {@code CustomerPermission.MANAGE}'s javadoc — except that setting or
 * clearing an address's map point is also open to {@code CUSTOMER.LOCATE} (core plan 31). Every path first needs
 * {@code CUSTOMER.READ}: a caller who cannot see the customer gets its 404.
 */
@Service
@Transactional(readOnly = true)
public class CustomerAddressService {

    private final CustomerService customers;
    private final CustomerAddressRepository addresses;

    private final AuthorizationService authorization;

    private final IdempotencyGuard idempotency;
    private final AuditLog audit;
    private final Clock clock;

    CustomerAddressService(CustomerService customers, CustomerAddressRepository addresses,
                           AuthorizationService authorization,
                           IdempotencyGuard idempotency, AuditLog audit, Clock clock) {
        this.audit = audit;
        this.clock = clock;
        this.idempotency = idempotency;
        this.authorization = authorization;
        this.customers = customers;
        this.addresses = addresses;
    }

    /**
     * {@link #create} accepting an optional {@code Idempotency-Key} (core plan 19e): with a key, a
     * retry returns the first call's stored response instead of creating a duplicate; without one,
     * exactly {@link #create}. The parent id is part of the stored request, so the same key sent
     * for a different parent is a conflict, not a replay.
     */
    @Transactional
    public IdempotentResult<CustomerAddressView> create(@Nullable String idempotencyKey, UUID customerId, CreateCustomerAddressCommand command) {
        return idempotency.executeOptional("customer.address.create", idempotencyKey, authorization.current().id(),
                Map.of("customerId", customerId, "command", command), 201, CustomerAddressView.class,
                () -> create(customerId, command));
    }

    @Transactional
    public CustomerAddressView create(UUID customerId, CreateCustomerAddressCommand command) {
        Customer customer = customers.requireManageable(customerId);

        CustomerAddress address = CustomerAddress.create(customer.getId(), command.addressType(),
                command.address(), command.isDefault());
        if (command.point() != null) {
            place(address, command.point());
        }

        CustomerAddress saved = addresses.save(address);
        if (command.point() != null) {
            addresses.flush();
            auditPoint("CUSTOMER.ADDRESS_POINT_SET", saved, "none");
        }
        return toView(saved);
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

    /**
     * Saves where an existing address is on the map (core plan 31). Allowed to whoever holds
     * {@code CUSTOMER.LOCATE} <em>or</em> {@code CUSTOMER.MANAGE} on the customer's organization: a delivery man
     * corrects a pin without being able to edit the customer. The address text is never touched; only the point
     * (and so the version) changes. The change is audited with before and after, written after the flush so a
     * refused write leaves no entry.
     */
    @Transactional
    public CustomerAddressView setPoint(UUID customerId, UUID addressId, long expectedVersion,
                                        SetAddressPointCommand command) {
        requireLocatable(customerId);
        CustomerAddress address = require(customerId, addressId);
        address.requireVersion(expectedVersion);
        String before = describe(address);
        place(address, command);
        addresses.flush();
        auditPoint("CUSTOMER.ADDRESS_POINT_SET", address, before);
        return toView(address);
    }

    /** Forgets an address's point. Clearing where there is none changes nothing, not even the version. */
    @Transactional
    public CustomerAddressView clearPoint(UUID customerId, UUID addressId, long expectedVersion) {
        requireLocatable(customerId);
        CustomerAddress address = require(customerId, addressId);
        address.requireVersion(expectedVersion);
        if (!address.hasPoint()) {
            return toView(address);
        }
        String before = describe(address);
        address.clearPoint();
        addresses.flush();
        auditPoint("CUSTOMER.ADDRESS_POINT_CLEARED", address, before);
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

    /** Readable (else 404, rule 16), then {@code LOCATE} or {@code MANAGE} (else the ordinary 403). */
    private void requireLocatable(UUID customerId) {
        var customer = customers.requireReadable(customerId);
        ScopeRef organization = ScopeRef.organization(customer.getOrganizationId());
        if (!authorization.has(CustomerPermission.MANAGE, organization)) {
            authorization.require(CustomerPermission.LOCATE, organization);
        }
    }

    private void place(CustomerAddress address, SetAddressPointCommand command) {
        address.placePoint(new GeoPoint(command.latitude(), command.longitude()), command.source(),
                command.accuracyMeters(), authorization.current().id(), clock.instant());
    }

    private void auditPoint(String action, CustomerAddress address, String before) {
        audit.record(action, "CUSTOMER_ADDRESS", address.getId(), Map.of(
                "customerId", address.getCustomerId().toString(),
                "before", before,
                "after", describe(address)));
    }

    /** {@code none}, or {@code lat,lng SOURCE ±accuracy m} - how the audit trail writes a point. */
    private static String describe(CustomerAddress address) {
        GeoPoint point = address.getPoint();
        if (point == null) {
            return "none";
        }
        String accuracy = address.getPointAccuracyMeters() == null ? ""
                : " ±" + address.getPointAccuracyMeters().toPlainString() + " m";
        return point.text() + " " + address.getPointSource() + accuracy;
    }

    private CustomerAddress require(UUID customerId, UUID addressId) {
        return addresses.findById(addressId)
                .filter(candidate -> candidate.getCustomerId().equals(customerId))
                .orElseThrow(() -> DomainException.notFound(
                        ADDRESS_NOT_FOUND, "customer address", addressId));
    }

    private static CustomerAddressView toView(CustomerAddress address) {
        return new CustomerAddressView(address.getId(), address.getCustomerId(),
                address.getAddressType(), address.getAddress(), address.isDefault(), pointOf(address),
                address.getVersion());
    }

    private static @Nullable GeoPointView pointOf(CustomerAddress address) {
        GeoPoint point = address.getPoint();
        return point == null ? null : new GeoPointView(point.latitude(), point.longitude(),
                address.getPointSource(), address.getPointAccuracyMeters(), address.getPointSetAt(),
                address.getPointSetBy());
    }
}
