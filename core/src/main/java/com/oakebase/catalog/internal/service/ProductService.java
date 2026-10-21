package com.oakebase.catalog.internal.service;

import com.oakebase.catalog.api.query.ProductQuery;
import com.oakebase.catalog.api.query.TaxCodeQuery;
import com.oakebase.catalog.api.query.UomConverter;
import com.oakebase.catalog.api.view.ProductSummary;
import com.oakebase.catalog.api.view.ProductView;
import com.oakebase.catalog.internal.domain.Product;
import com.oakebase.catalog.internal.permission.CatalogPermission;
import com.oakebase.catalog.internal.persistence.ProductRepository;
import com.oakebase.catalog.internal.service.command.CreateProductCommand;
import com.oakebase.catalog.internal.service.command.UpdateProductCommand;
import com.oakebase.organization.api.query.OrganizationQuery;
import com.oakebase.platform.api.error.CommonError;
import com.oakebase.platform.api.error.DomainException;
import com.oakebase.platform.api.idempotency.IdempotencyGuard;
import com.oakebase.platform.api.idempotency.IdempotentResult;
import com.oakebase.platform.api.security.AuthorizationService;
import com.oakebase.platform.api.security.ScopeRef;
import com.oakebase.platform.api.web.Cursor;
import com.oakebase.platform.api.web.CursorPage;
import com.oakebase.platform.api.web.SearchText;
import com.oakebase.shared.Code;
import com.oakebase.shared.LifecycleStatus;
import org.jspecify.annotations.Nullable;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import static com.oakebase.catalog.internal.error.CatalogError.PRODUCT_ALREADY_HAS_VARIANTS;
import static com.oakebase.catalog.internal.error.CatalogError.PRODUCT_BARCODE_TAKEN;
import static com.oakebase.catalog.internal.error.CatalogError.PRODUCT_CATEGORY_NOT_FOUND;
import static com.oakebase.catalog.internal.error.CatalogError.PRODUCT_CODE_TAKEN;
import static com.oakebase.catalog.internal.error.CatalogError.PRODUCT_NOT_FOUND;
import static com.oakebase.catalog.internal.error.CatalogError.PRODUCT_ORGANIZATION_INACTIVE;
import static com.oakebase.catalog.internal.error.CatalogError.PRODUCT_PARENT_HAS_PARENT;
import static com.oakebase.catalog.internal.error.CatalogError.PRODUCT_PARENT_NOT_FOUND;
import static com.oakebase.catalog.internal.error.CatalogError.PRODUCT_TAX_CODE_NOT_FOUND;
import static com.oakebase.catalog.internal.error.CatalogError.PRODUCT_UOM_NOT_FOUND;

/**
 * The transaction boundary for products — the complex aggregate in this module.
 *
 * <p>Three cross-aggregate checks live here rather than in {@link Product}, because each needs a
 * repository: the category (if any) belongs to this organization and is active, the base unit of
 * measure is active, the tax code (if any) is active, and a parent (if any) belongs to this
 * organization and is not itself a variant. {@link Product}'s own invariant — batch-tracked
 * requires a shelf life — is the one check that does not need another aggregate, so it lives there.
 */
@Service
@Transactional(readOnly = true)
public class ProductService implements ProductQuery {

    private final AuthorizationService authorization;
    private final ProductRepository products;
    private final OrganizationQuery organizations;
    private final CategoryService categories;
    private final UomConverter uoms;
    private final TaxCodeQuery taxCodes;

    private final IdempotencyGuard idempotency;

    ProductService(ProductRepository products, OrganizationQuery organizations,
                   CategoryService categories, UomConverter uoms, TaxCodeQuery taxCodes,
                   AuthorizationService authorization,
                   IdempotencyGuard idempotency) {
        this.idempotency = idempotency;
        this.authorization = authorization;
        this.products = products;
        this.organizations = organizations;
        this.categories = categories;
        this.uoms = uoms;
        this.taxCodes = taxCodes;
    }

    /**
     * Loads and authorizes in one step, the same reasoning as {@code CategoryService.requireReadable}:
     * there is no {@code PRODUCT} {@code ScopeType}, so the only way to learn a product's scope is
     * to read the row, and a 403 here would confirm the product exists (rule 16).
     *
     * <p>Package-private, not {@code private}: {@code UomConversionService} and {@code
     * PriceListService} reuse this exact check rather than re-deriving it — both hang a sub-resource
     * off a product and need the identical "does this product exist, and may this caller read it"
     * question answered the same way, including the same {@code NOT_FOUND} shape.
     */
    Product requireReadable(UUID productId) {
        Product product = products.findById(productId)
                .orElseThrow(() -> DomainException.notFound(PRODUCT_NOT_FOUND, "product", productId));
        if (!authorization.has(CatalogPermission.PRODUCT_READ,
                ScopeRef.organization(product.getOrganizationId()))) {
            throw DomainException.notFound(PRODUCT_NOT_FOUND, "product", productId);
        }
        return product;
    }

    /** Package-private for the same reason as {@link #requireReadable} — see there. */
    Product requireManageable(UUID productId) {
        Product product = requireReadable(productId);
        authorization.require(CatalogPermission.PRODUCT_MANAGE,
                ScopeRef.organization(product.getOrganizationId()));
        return product;
    }

    // ---------------------------------------------------------------- commands

    /**
     * {@link #create} accepting an optional {@code Idempotency-Key} (core plan 19e): with a key, a
     * retry returns the first call's stored response instead of creating a duplicate or answering
     * that the code is taken; without one, exactly {@link #create}.
     */
    @Transactional
    public IdempotentResult<ProductView> create(@Nullable String idempotencyKey, CreateProductCommand command) {
        return idempotency.executeOptional("catalog.product.create", idempotencyKey, authorization.current().id(),
                command, 201, ProductView.class, () -> create(command));
    }

    @Transactional
    public ProductView create(CreateProductCommand command) {
        authorization.require(CatalogPermission.PRODUCT_MANAGE,
                ScopeRef.organization(command.organizationId()));
        requireActiveOrganization(command.organizationId());
        requireCodeAvailable(command.organizationId(), command.code());
        requireBarcodeAvailable(command.organizationId(), command.barcode());
        requireValidCategory(command.organizationId(), command.categoryId());
        requireValidUom(command.baseUomId());
        requireValidTaxCode(command.taxCodeId());
        requireValidParent(command.organizationId(), null, command.parentProductId());

        Product product = Product.create(command.organizationId(), command.code(), command.name(),
                command.description(), command.categoryId(), command.baseUomId(),
                command.taxCodeId(), command.parentProductId(), command.brand(),
                command.barcode(), command.manufacturer(), command.netWeight(),
                command.packSize(), command.countryOfOrigin(), command.reorderPoint(),
                command.attributes(), command.batchTracked(), command.shelfLifeDays());

        return toView(products.save(product));
    }

    /**
     * @param expectedVersion the version the caller's {@code If-Match} named, compared inside the
     *                        writing transaction — see {@code LocationService.update}.
     */
    @Transactional
    public ProductView update(UUID id, long expectedVersion, UpdateProductCommand command) {
        Product product = requireManageable(id);
        product.requireVersion(expectedVersion);

        UUID organizationId = product.getOrganizationId();
        if (!Objects.equals(command.barcode(), product.getBarcode())) {
            requireBarcodeAvailable(organizationId, command.barcode());
        }
        // Only re-validated when it is actually changing — same reasoning as barcode above. The
        // request is a full replace, so an unchanged categoryId is echoed back on every ordinary
        // edit; requiring it to still be active would make archiving a category retroactively
        // freeze every product filed under it, unable even to be renamed.
        if (!Objects.equals(command.categoryId(), product.getCategoryId())) {
            requireValidCategory(organizationId, command.categoryId());
        }
        requireValidUom(command.baseUomId());
        requireValidTaxCode(command.taxCodeId());
        requireValidParent(organizationId, id, command.parentProductId());

        product.update(command.name(), command.description(), command.categoryId(),
                command.baseUomId(), command.taxCodeId(), command.parentProductId(),
                command.brand(), command.barcode(), command.manufacturer(), command.netWeight(),
                command.packSize(), command.countryOfOrigin(), command.reorderPoint(),
                command.attributes(), command.batchTracked(), command.shelfLifeDays());

        products.flush();
        return toView(product);
    }

    @Transactional
    public ProductView archive(UUID id) {
        Product product = requireManageable(id);
        product.archive();
        products.flush();
        return toView(product);
    }

    @Transactional
    public ProductView activate(UUID id) {
        Product product = requireManageable(id);
        requireActiveOrganization(product.getOrganizationId());
        product.activate();
        products.flush();
        return toView(product);
    }

    // ---------------------------------------------------------------- queries

    /** Same reasoning as {@code CategoryService.listFor}: all-or-nothing, one shared scope. */
    @Transactional(readOnly = true)
    public CursorPage<ProductView> listFor(UUID organizationId, String q, String cursor, int limit) {
        if (!authorization.has(CatalogPermission.PRODUCT_READ, ScopeRef.organization(organizationId))) {
            return CursorPage.empty();
        }
        int size = Cursor.limit(limit);
        List<String> after = Cursor.decode(cursor, "products", 2);
        String search = SearchText.normalize(q);
        List<Product> fetched = search != null
                ? products.search(organizationId, SearchText.prefix(search), SearchText.contains(search),
                        after == null ? null : Cursor.key(after.get(0), Code::of).value(),
                        after == null ? null : Cursor.uuid(after.get(1)), size + 1)
                : after == null
                ? products.firstPage(organizationId, Limit.of(size + 1))
                : products.pageAfter(organizationId, Cursor.key(after.get(0), Code::of),
                        Cursor.uuid(after.get(1)), Limit.of(size + 1));
        return CursorPage.of(fetched, size, ProductService::toView,
                last -> Cursor.encode("products", last.getCode(), last.getId()));
    }

    public ProductView getById(UUID id) {
        return toView(requireReadable(id));
    }

    /** Every product pointing at {@code id} as its parent — nothing inherited, nothing merged. */
    public List<ProductView> variantsOf(UUID id) {
        requireReadable(id);
        return products.findByParentProductIdOrderByCodeAsc(id).stream()
                .map(ProductService::toView)
                .toList();
    }

    @Override
    public Optional<ProductView> findById(UUID id) {
        return products.findById(id).map(ProductService::toView);
    }

    @Override
    public boolean existsAndActive(UUID id) {
        return products.existsByIdAndStatus(id, LifecycleStatus.ACTIVE);
    }

    @Override
    public Optional<UUID> organizationOf(UUID productId) {
        return products.findOrganizationIdById(productId);
    }

    @Override
    public Optional<UUID> baseUomOf(UUID productId) {
        return products.findBaseUomIdById(productId);
    }

    /**
     * Inventory asks this before every movement (spec §8.4): a batch-tracked product requires one.
     * Fails <strong>closed</strong> for a product id that resolves to nothing — {@code true}, not
     * {@code false} — because the two safe defaults differ by direction: a location's {@code
     * allow_negative_stock} defaults to {@code false} because {@code false} is the
     * strict answer for that question, but here {@code false} is the <em>permissive</em> one — it
     * tells inventory a batch is not required, and an untracked movement posts. An unknown product
     * id should never reach this in practice (inventory validates existence first), so the only
     * live consequence of the default is which way a bug fails.
     */
    @Override
    public boolean isBatchTracked(UUID productId) {
        return products.findBatchTrackedById(productId).orElse(true);
    }

    @Override
    public Optional<Integer> shelfLifeDaysOf(UUID productId) {
        return products.findShelfLifeDaysById(productId);
    }

    // ---------------------------------------------------------------- helpers

    private void requireActiveOrganization(UUID organizationId) {
        if (!organizations.existsAndActive(organizationId)) {
            throw DomainException.conflict(PRODUCT_ORGANIZATION_INACTIVE,
                    "organization " + organizationId + " does not exist or is archived",
                    Map.of("organizationId", organizationId.toString()));
        }
    }

    private void requireCodeAvailable(UUID organizationId, Code code) {
        if (products.existsByOrganizationIdAndCode(organizationId, code)) {
            throw DomainException.conflict(PRODUCT_CODE_TAKEN,
                    "product code " + code + " is already used in this organization",
                    Map.of("code", code.value()));
        }
    }

    /**
     * Called on create (where no row can collide with itself) and on update only when the barcode
     * is actually changing (see the caller) — so "taken" here always means taken by a different row.
     */
    private void requireBarcodeAvailable(UUID organizationId, String barcode) {
        if (barcode == null) {
            return;
        }
        if (products.existsByOrganizationIdAndBarcode(organizationId, barcode)) {
            throw DomainException.conflict(PRODUCT_BARCODE_TAKEN,
                    "barcode " + barcode + " is already used in this organization",
                    Map.of("barcode", barcode));
        }
    }

    private void requireValidCategory(UUID organizationId, UUID categoryId) {
        if (categoryId == null) {
            return;
        }
        if (!categories.existsActiveInOrganization(categoryId, organizationId)) {
            throw DomainException.conflict(PRODUCT_CATEGORY_NOT_FOUND,
                    "no active category " + categoryId + " in this organization",
                    Map.of("categoryId", categoryId.toString()));
        }
    }

    private void requireValidUom(UUID baseUomId) {
        if (!uoms.existsAndActive(baseUomId)) {
            throw DomainException.conflict(PRODUCT_UOM_NOT_FOUND,
                    "no active unit of measure " + baseUomId,
                    Map.of("baseUomId", String.valueOf(baseUomId)));
        }
    }

    private void requireValidTaxCode(UUID taxCodeId) {
        if (taxCodeId == null) {
            return;
        }
        if (!taxCodes.existsAndActive(taxCodeId)) {
            throw DomainException.conflict(PRODUCT_TAX_CODE_NOT_FOUND,
                    "no active tax code " + taxCodeId,
                    Map.of("taxCodeId", taxCodeId.toString()));
        }
    }

    /**
     * The one-level-deep variant rule, checked from <strong>both</strong> directions.
     *
     * <p>The direction that was missing: whether {@code selfId} itself already has variants
     * pointing at it. Checking only the proposed parent's own parent (the other direction, below)
     * catches "make B a variant of a variant" but not "make a product that already has variants
     * itself become someone else's variant" — two ordinary requests, A → B then B → A's-new-parent,
     * would otherwise build a depth-2 chain one edge at a time with neither request individually
     * looking illegal. {@code selfId} is null on create, where a just-created row cannot yet have
     * variants, so the check is skipped rather than run against a row that does not exist yet.
     *
     * @param selfId the product being updated (so it cannot name itself as its own parent, and so
     *               its own existing variants can be checked), or null on create
     */
    private void requireValidParent(UUID organizationId, UUID selfId, UUID parentProductId) {
        if (parentProductId == null) {
            return;
        }
        if (parentProductId.equals(selfId)) {
            throw new DomainException(CommonError.VALIDATION_FAILED,
                    "a product cannot be its own parent");
        }
        if (selfId != null && products.existsByParentProductId(selfId)) {
            throw DomainException.conflict(PRODUCT_ALREADY_HAS_VARIANTS,
                    "product " + selfId + " already has variants and cannot itself become one",
                    Map.of("productId", selfId.toString()));
        }
        // One code for "does not exist" and "exists in a different organization" — see
        // PRODUCT_PARENT_NOT_FOUND's javadoc. A caller holding only PRODUCT_MANAGE in their own
        // organization must not be able to use a distinguishing error to probe which ids are real
        // in organizations they cannot otherwise see (rule 16).
        if (!products.existsByIdAndOrganizationId(parentProductId, organizationId)) {
            throw DomainException.conflict(PRODUCT_PARENT_NOT_FOUND,
                    "no product " + parentProductId + " in this organization",
                    Map.of("parentProductId", parentProductId.toString()));
        }
        if (products.findParentProductIdById(parentProductId).isPresent()) {
            throw DomainException.conflict(PRODUCT_PARENT_HAS_PARENT,
                    "product " + parentProductId + " is itself a variant and cannot be a parent",
                    Map.of("parentProductId", parentProductId.toString()));
        }
    }

    private static ProductView toView(Product product) {
        return new ProductView(
                product.getId(),
                product.getOrganizationId(),
                product.getCode(),
                product.getName(),
                product.getDescription(),
                product.getCategoryId(),
                product.getBaseUomId(),
                product.getTaxCodeId(),
                product.getParentProductId(),
                product.getBrand(),
                product.getBarcode(),
                product.getManufacturer(),
                product.getNetWeight(),
                product.getPackSize(),
                product.getCountryOfOrigin(),
                product.getReorderPoint(),
                product.getAttributes(),
                product.isBatchTracked(),
                product.getShelfLifeDays(),
                product.getStatus(),
                product.getVersion());
    }

    @Override
    @Transactional(readOnly = true)
    public Map<UUID, ProductSummary> summariesOf(Collection<UUID> ids) {
        if (ids.isEmpty()) {
            return Map.of();
        }
        return products.summariesByIdIn(Set.copyOf(ids)).stream()
                .collect(Collectors.toMap(ProductSummary::id, summary -> summary));
    }

    @Override
    @Transactional(readOnly = true)
    public Set<UUID> batchTrackedOf(Collection<UUID> productIds) {
        if (productIds.isEmpty()) {
            return Set.of();
        }
        return Set.copyOf(products.batchTrackedIdsIn(Set.copyOf(productIds)));
    }

    @Override
    @Transactional(readOnly = true)
    public Map<UUID, UUID> categoriesOf(Collection<UUID> productIds) {
        if (productIds.isEmpty()) {
            return Map.of();
        }
        return products.categoriesByIdIn(Set.copyOf(productIds)).stream()
                .collect(Collectors.toMap(ProductRepository.CategoryRow::getProductId,
                        ProductRepository.CategoryRow::getCategoryId));
    }

    @Override
    @Transactional(readOnly = true)
    public Map<UUID, UUID> baseUomsOf(Collection<UUID> productIds) {
        if (productIds.isEmpty()) {
            return Map.of();
        }
        return products.baseUomsByIdIn(Set.copyOf(productIds)).stream()
                .collect(Collectors.toMap(ProductRepository.BaseUomRow::getProductId,
                        ProductRepository.BaseUomRow::getBaseUomId));
    }
}
