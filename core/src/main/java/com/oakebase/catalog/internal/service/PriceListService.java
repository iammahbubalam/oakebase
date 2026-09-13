package com.oakebase.catalog.internal.service;

import com.oakebase.catalog.api.query.PriceQuery;
import com.oakebase.catalog.api.view.PriceView;
import com.oakebase.catalog.internal.domain.PriceList;
import com.oakebase.catalog.internal.domain.Product;
import com.oakebase.catalog.internal.permission.CatalogPermission;
import com.oakebase.catalog.internal.persistence.PriceListRepository;
import com.oakebase.catalog.internal.service.command.SetPriceCommand;
import com.oakebase.platform.api.error.CommonError;
import com.oakebase.platform.api.error.DomainException;
import com.oakebase.platform.api.security.AuthorizationService;
import com.oakebase.platform.api.security.ScopeRef;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;

import static com.oakebase.catalog.internal.error.CatalogError.PRICE_NOT_FOUND;
import static com.oakebase.catalog.internal.error.CatalogError.PRODUCT_NOT_FOUND;

/**
 * The transaction boundary for a product's price within one organization.
 *
 * <p>{@code organizationId} arrives from the caller on every method here (plan 05's API surface),
 * even though a product already belongs to exactly one organization and the two can never
 * legitimately differ. It is not redundant plumbing: it is what {@code PRICE_READ}/{@code
 * PRICE_MANAGE} are checked against, the same reason {@code UomService.requireManage} takes a
 * caller organization for otherwise-global data. A mismatch is treated as the product not existing
 * for that organization (rule 16) rather than exposed as a distinct error — the caller learns
 * nothing about which organization a product actually belongs to.
 */
@Service
@Transactional(readOnly = true)
public class PriceListService implements PriceQuery {

    private final ProductService products;
    private final PriceListRepository prices;
    private final AuthorizationService authorization;

    PriceListService(ProductService products, PriceListRepository prices,
                     AuthorizationService authorization) {
        this.products = products;
        this.prices = prices;
        this.authorization = authorization;
    }

    public PriceView get(UUID productId, UUID organizationId) {
        Product product = products.requireReadable(productId);
        requireMatchingOrganization(product, organizationId);
        authorization.require(CatalogPermission.PRICE_READ, ScopeRef.organization(organizationId));

        return prices.findByOrganizationIdAndProductId(organizationId, productId)
                .map(PriceListService::toView)
                .orElseThrow(() -> DomainException.notFound(PRICE_NOT_FOUND, "price", productId));
    }

    /**
     * @param expectedVersion the {@code If-Match} version, or empty if the caller sent none — see
     *                        {@link com.oakebase.platform.api.web.ETag#optional}.
     *                        Required when a price already exists for this product; ignored when
     *                        this call creates the first one, since there is nothing yet to match.
     *
     *                        <p><strong>Race-safe by construction, not by locking.</strong> The
     *                        obvious read-check-write — check for an existing row, branch, then
     *                        save — lets two callers racing to set the *first* price for one
     *                        product both see no row, both attempt an insert, and leave the loser
     *                        with a raw unique-constraint violation reported as a generic conflict
     *                        instead of the precise "someone else just created this" answer. This
     *                        method instead lets Postgres itself decide who won: {@link
     *                        PriceListRepository#insertIfAbsent} is an atomic {@code INSERT ... ON
     *                        CONFLICT DO NOTHING}, and a return of {@code 0} means the row now
     *                        exists — so the loser falls straight into the ordinary versioned-update
     *                        path below, which is the correct answer for a row that exists.
     */
    @Transactional
    public PriceView set(UUID productId, Optional<Long> expectedVersion, SetPriceCommand command) {
        Product product = products.requireReadable(productId);
        requireMatchingOrganization(product, command.organizationId());
        authorization.require(CatalogPermission.PRICE_MANAGE,
                ScopeRef.organization(command.organizationId()));

        // Validated before either write path — insertIfAbsent is native SQL that bypasses the
        // PriceList constructor entirely, so this is the one place both paths share the guard.
        BigDecimal price = PriceList.requireValid(command.price());

        Optional<PriceList> existing =
                prices.findByOrganizationIdAndProductId(command.organizationId(), productId);

        if (existing.isEmpty()) {
            int inserted = prices.insertIfAbsent(command.organizationId(), productId, price);
            if (inserted == 1) {
                return toView(prices.findByOrganizationIdAndProductId(command.organizationId(), productId)
                        .orElseThrow(() -> new IllegalStateException(
                                "price row just inserted is not visible to the same transaction")));
            }
            // Lost the race — see the method javadoc. Fall through to the update path below.
            existing = prices.findByOrganizationIdAndProductId(command.organizationId(), productId);
        }

        PriceList priceList = existing.orElseThrow(() -> new IllegalStateException(
                "insertIfAbsent reported a conflicting row, but none is visible"));
        if (expectedVersion.isEmpty()) {
            throw new DomainException(CommonError.PRECONDITION_REQUIRED,
                    "If-Match header is required; GET the price first and send back its ETag");
        }
        priceList.requireVersion(expectedVersion.get());
        priceList.reprice(price);
        prices.flush();
        return toView(priceList);
    }

    @Override
    public Optional<PriceView> find(UUID organizationId, UUID productId) {
        return prices.findByOrganizationIdAndProductId(organizationId, productId)
                .map(PriceListService::toView);
    }

    private void requireMatchingOrganization(Product product, UUID organizationId) {
        if (!product.getOrganizationId().equals(organizationId)) {
            throw DomainException.notFound(PRODUCT_NOT_FOUND, "product", product.getId());
        }
    }

    private static PriceView toView(PriceList priceList) {
        return new PriceView(priceList.getId(), priceList.getOrganizationId(),
                priceList.getProductId(), priceList.getPrice(), priceList.getVersion());
    }
}
