package com.oakebase.catalog.internal.service;

import com.oakebase.catalog.api.query.UomConverter;
import com.oakebase.catalog.api.view.UomConversionView;
import com.oakebase.catalog.internal.domain.Product;
import com.oakebase.catalog.internal.domain.UomConversion;
import com.oakebase.catalog.internal.persistence.UomConversionRepository;
import com.oakebase.catalog.internal.service.command.CreateUomConversionCommand;
import com.oakebase.platform.api.error.DomainException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.oakebase.catalog.internal.error.CatalogError.CONVERSION_EXISTS;
import static com.oakebase.catalog.internal.error.CatalogError.CONVERSION_NOT_FOUND;
import static com.oakebase.catalog.internal.error.CatalogError.PRODUCT_UOM_NOT_FOUND;

/**
 * The transaction boundary for a product's unit-of-measure conversions. Guarded by
 * {@code PRODUCT_MANAGE}/{@code PRODUCT_READ} on the owning product — see
 * {@code CatalogPermission.PRODUCT_MANAGE}'s javadoc: managing conversions is part of managing the
 * product, not a permission of its own.
 */
@Service
@Transactional(readOnly = true)
public class UomConversionService {

    private final ProductService products;
    private final UomConversionRepository conversions;
    private final UomConverter uoms;

    UomConversionService(ProductService products, UomConversionRepository conversions,
                         UomConverter uoms) {
        this.products = products;
        this.conversions = conversions;
        this.uoms = uoms;
    }

    @Transactional
    public UomConversionView create(UUID productId, CreateUomConversionCommand command) {
        Product product = products.requireManageable(productId);
        requireActiveUom(command.fromUomId());
        requireActiveUom(command.toUomId());
        requireNotDuplicate(productId, command.fromUomId(), command.toUomId());

        UomConversion conversion = UomConversion.create(product.getId(), command.fromUomId(),
                command.toUomId(), command.factor());

        return toView(conversions.save(conversion));
    }

    @Transactional
    public void delete(UUID productId, UUID conversionId) {
        products.requireManageable(productId);
        UomConversion conversion = conversions.findById(conversionId)
                .filter(candidate -> candidate.getProductId().equals(productId))
                .orElseThrow(() -> DomainException.notFound(
                        CONVERSION_NOT_FOUND, "unit-of-measure conversion", conversionId));
        conversions.delete(conversion);
    }

    public List<UomConversionView> listFor(UUID productId) {
        products.requireReadable(productId);
        return conversions.findByProductId(productId).stream()
                .map(UomConversionService::toView)
                .toList();
    }

    /**
     * {@code PRODUCT_UOM_NOT_FOUND} (400), not the module-level {@code UOM_NOT_FOUND} (404) — the
     * same condition {@code ProductService.requireValidUom} reports, and it must answer the same
     * way: this is a validation failure on a request that named a unit of measure, not a lookup on
     * the unit itself, and a conversion referencing an inactive unit should not read as "the product
     * does not exist" the way a bare 404 here would.
     */
    private void requireActiveUom(UUID uomId) {
        if (!uoms.existsAndActive(uomId)) {
            throw DomainException.conflict(PRODUCT_UOM_NOT_FOUND, "no active unit of measure " + uomId,
                    Map.of("uomId", uomId.toString()));
        }
    }

    private void requireNotDuplicate(UUID productId, UUID fromUomId, UUID toUomId) {
        if (conversions.existsByProductIdAndFromUomIdAndToUomId(productId, fromUomId, toUomId)) {
            throw DomainException.conflict(CONVERSION_EXISTS,
                    "this product already has a conversion between these units",
                    Map.of("fromUomId", fromUomId.toString(), "toUomId", toUomId.toString()));
        }
    }

    private static UomConversionView toView(UomConversion conversion) {
        return new UomConversionView(conversion.getId(), conversion.getProductId(),
                conversion.getFromUomId(), conversion.getToUomId(), conversion.getFactor());
    }
}
