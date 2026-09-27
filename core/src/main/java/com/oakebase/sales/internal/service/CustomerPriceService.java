package com.oakebase.sales.internal.service;

import com.oakebase.catalog.api.query.UomConverter;
import com.oakebase.catalog.api.view.ProductSummary;
import com.oakebase.platform.api.error.DomainException;
import com.oakebase.platform.api.idempotency.IdempotencyGuard;
import com.oakebase.platform.api.idempotency.IdempotentResult;
import com.oakebase.platform.api.security.AuthorizationService;
import com.oakebase.platform.api.security.ScopeRef;
import com.oakebase.sales.internal.domain.CustomerPrice;
import com.oakebase.sales.internal.permission.SalesPermission;
import com.oakebase.sales.internal.persistence.CustomerPriceRepository;
import com.oakebase.sales.internal.service.command.SetCustomerPriceCommand;
import com.oakebase.sales.internal.web.view.CustomerPriceResponse;
import com.oakebase.sales.internal.web.view.PriceSuggestionResponse;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.oakebase.sales.internal.error.SalesError.CUSTOMER_NOT_FOUND;
import static com.oakebase.sales.internal.error.SalesError.CUSTOMER_PRICE_EXISTS;
import static com.oakebase.sales.internal.error.SalesError.PRICE_REQUIRED;
import static com.oakebase.sales.internal.error.SalesError.UOM_INACTIVE;

/**
 * A customer's own selling prices (plan 16): set one from a moment on, read the history, and ask
 * what a line would be pre-filled with. Setting needs {@code SALES.MANAGE_PRICES}; reading needs
 * {@code SALES.READ}; both at the organization.
 */
@Service
@Transactional(readOnly = true)
public class CustomerPriceService {

    private final CustomerPriceRepository prices;
    private final SalesPriceBook priceBook;
    private final SalesValidation validation;
    private final UomConverter units;
    private final AuthorizationService authorization;
    private final IdempotencyGuard idempotency;
    private final SalesLabels labels;

    CustomerPriceService(CustomerPriceRepository prices, SalesPriceBook priceBook,
                         SalesValidation validation, UomConverter units,
                         AuthorizationService authorization, IdempotencyGuard idempotency, SalesLabels labels) {
        this.labels = labels;
        this.prices = prices;
        this.priceBook = priceBook;
        this.validation = validation;
        this.units = units;
        this.authorization = authorization;
        this.idempotency = idempotency;
    }

    @Transactional
    public IdempotentResult<CustomerPriceResponse> set(String idempotencyKey, SetCustomerPriceCommand command) {
        return idempotency.execute("sales.customerPrice.set",
                authorization.current().id() + ":" + idempotencyKey, command, 201,
                CustomerPriceResponse.class, () -> toResponse(doSet(command)));
    }

    private CustomerPrice doSet(SetCustomerPriceCommand command) {
        authorization.require(SalesPermission.MANAGE_PRICES, ScopeRef.organization(command.organizationId()));
        validation.requireActiveCustomerInOrg(command.customerId(), command.organizationId());
        validation.requireActiveProductInOrg(command.productId(), command.organizationId());
        if (!units.existsAndActive(command.uomId())) {
            throw DomainException.conflict(UOM_INACTIVE, "unit " + command.uomId() + " does not exist or is archived",
                    Map.of("uomId", command.uomId().toString()));
        }
        // Microseconds: what timestamptz stores, so the check below compares what the row will hold.
        Instant effectiveFrom = (command.effectiveFrom() != null ? command.effectiveFrom() : Instant.now())
                .truncatedTo(ChronoUnit.MICROS);
        if (prices.existsByCustomerIdAndProductIdAndUomIdAndEffectiveFrom(command.customerId(),
                command.productId(), command.uomId(), effectiveFrom)) {
            throw DomainException.conflict(CUSTOMER_PRICE_EXISTS,
                    "customer " + command.customerId() + " already has a price for this product and unit from "
                            + effectiveFrom + " — set the correction from a later moment",
                    Map.of("effectiveFrom", effectiveFrom.toString()));
        }
        return prices.saveAndFlush(CustomerPrice.set(command.organizationId(), command.customerId(),
                command.productId(), command.uomId(), command.unitPrice(), effectiveFrom,
                authorization.current().id()));
    }

    public List<CustomerPriceResponse> history(UUID organizationId, UUID customerId) {
        requireReadableCustomer(organizationId, customerId);
        return toResponses(prices.findByCustomerIdOrderByProductIdAscEffectiveFromDesc(customerId));
    }

    /** What a new line for this customer, product and unit would be pre-filled with, now. */
    public PriceSuggestionResponse suggest(UUID organizationId, UUID customerId, UUID productId, UUID uomId) {
        requireReadableCustomer(organizationId, customerId);
        validation.requireActiveProductInOrg(productId, organizationId);
        return priceBook.suggest(organizationId, customerId, productId, uomId, Instant.now())
                .map(s -> new PriceSuggestionResponse(s.unitPrice(), s.source()))
                .orElseThrow(() -> new DomainException(PRICE_REQUIRED,
                        "neither the customer nor the catalog has a price for product " + productId,
                        Map.of("productId", productId.toString())));
    }

    /** An organization the caller cannot read looks exactly like a customer that is not in it:
     *  {@code SALES.CUSTOMER_NOT_FOUND} either way (rule 16), never a 403 that confirms the
     *  organization exists. */
    private void requireReadableCustomer(UUID organizationId, UUID customerId) {
        if (!authorization.has(SalesPermission.READ, ScopeRef.organization(organizationId))) {
            throw DomainException.notFound(CUSTOMER_NOT_FOUND, "customer", customerId);
        }
        validation.requireCustomerInOrg(customerId, organizationId);
    }

    private CustomerPriceResponse toResponse(CustomerPrice price) {
        return toResponses(List.of(price)).getFirst();
    }

    /** Product and unit names for the whole history at once (core plan 19b). */
    private List<CustomerPriceResponse> toResponses(List<CustomerPrice> history) {
        SalesLabels.Request request = labels.request();
        history.forEach(price -> request.product(price.getProductId()).uom(price.getUomId()));
        SalesLabels.Labels names = request.resolve();
        return history.stream().map(price -> {
            ProductSummary product = names.product(price.getProductId());
            return new CustomerPriceResponse(price.getId(), price.getOrganizationId(), price.getCustomerId(),
                    price.getProductId(), product.code(), product.name(), price.getUomId(),
                    names.uom(price.getUomId()).code(), price.getUnitPrice(), price.getEffectiveFrom(),
                    price.getCreatedAt());
        }).toList();
    }
}
