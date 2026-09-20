package com.oakebase.catalog.internal.error;

import com.oakebase.platform.api.error.ErrorCode;
import com.oakebase.platform.api.error.Problem;

/**
 * Everything this module can refuse, in one file.
 *
 * <p>Enumerable on purpose: a reader can see the complete set of failures without grepping throw
 * sites, and a client can be handed the list as documentation.
 *
 * <p>{@code PRODUCT.*} for product-specific failures, matching how {@code organization} splits
 * {@code BRANCH.*}/{@code WAREHOUSE.*} from {@code ORGANIZATION.*} — product is the one entity here
 * with enough of its own failure modes to earn the split. Everything else answers to
 * {@code CATALOG.*}.
 *
 * <p>Not published in {@code api}. Other modules have no reason to branch on these — they call the
 * query interfaces, which return {@code Optional}. Only HTTP clients see the codes.
 */
public enum CatalogError implements ErrorCode {

    CATEGORY_NOT_FOUND("CATALOG.CATEGORY_NOT_FOUND", Problem.NOT_FOUND,
            "No category exists with that id."),
    CATEGORY_CODE_TAKEN("CATALOG.CATEGORY_CODE_TAKEN", Problem.CONFLICT,
            "Another category in this organization already uses this code."),
    CATEGORY_ORGANIZATION_INACTIVE("CATALOG.CATEGORY_ORGANIZATION_INACTIVE", Problem.CONFLICT,
            "The organization does not exist or is archived. Both are reported the same way so "
                    + "the response cannot be used to probe for existence."),

    UOM_NOT_FOUND("CATALOG.UOM_NOT_FOUND", Problem.NOT_FOUND,
            "No unit of measure exists with that id."),
    UOM_CODE_TAKEN("CATALOG.UOM_CODE_TAKEN", Problem.CONFLICT,
            "Another unit of measure already uses this code. Codes are unique across the whole "
                    + "deployment — units are global, not per organization."),

    TAX_CODE_NOT_FOUND("CATALOG.TAX_CODE_NOT_FOUND", Problem.NOT_FOUND,
            "No tax code exists with that id."),
    TAX_CODE_TAKEN("CATALOG.TAX_CODE_TAKEN", Problem.CONFLICT,
            "Another tax code already uses this code. Codes are unique across the whole "
                    + "deployment — tax codes are global, not per organization."),

    PRODUCT_NOT_FOUND("PRODUCT.NOT_FOUND", Problem.NOT_FOUND,
            "No product exists with that id."),
    PRODUCT_CODE_TAKEN("PRODUCT.CODE_TAKEN", Problem.CONFLICT,
            "Another product in this organization already uses this code."),
    PRODUCT_BARCODE_TAKEN("PRODUCT.BARCODE_TAKEN", Problem.CONFLICT,
            "Another product in this organization already uses this barcode."),
    PRODUCT_ORGANIZATION_INACTIVE("PRODUCT.ORGANIZATION_INACTIVE", Problem.CONFLICT,
            "The organization does not exist or is archived."),
    PRODUCT_SHELF_LIFE_REQUIRED("PRODUCT.SHELF_LIFE_REQUIRED", Problem.VALIDATION,
            "A batch-tracked product must declare a shelf life in days."),
    PRODUCT_CATEGORY_NOT_FOUND("PRODUCT.CATEGORY_NOT_FOUND", Problem.VALIDATION,
            "No active category with that id in this organization."),
    PRODUCT_UOM_NOT_FOUND("PRODUCT.UOM_NOT_FOUND", Problem.VALIDATION,
            "No active unit of measure with that id."),
    PRODUCT_TAX_CODE_NOT_FOUND("PRODUCT.TAX_CODE_NOT_FOUND", Problem.VALIDATION,
            "No active tax code with that id."),
    /**
     * Covers both "no such product" and "that product belongs to a different organization" — one
     * code for both, deliberately. Two codes would let a caller holding no more than {@code
     * PRODUCT_MANAGE} in their own organization use the response as an oracle for which ids are
     * real in organizations they cannot see (rule 16): a distinguishing code on an otherwise
     * identical 400 is exactly the leak rule 16 exists to close.
     */
    PRODUCT_PARENT_NOT_FOUND("PRODUCT.PARENT_NOT_FOUND", Problem.VALIDATION,
            "No active product with that id in this organization, to use as a parent."),
    PRODUCT_PARENT_HAS_PARENT("PRODUCT.PARENT_HAS_PARENT", Problem.VALIDATION,
            "A product that is itself a variant cannot be made the parent of another — variant "
                    + "grouping is one level deep."),
    PRODUCT_ALREADY_HAS_VARIANTS("PRODUCT.ALREADY_HAS_VARIANTS", Problem.VALIDATION,
            "A product that other products already point to as their parent cannot itself be made "
                    + "a variant of something else — variant grouping is one level deep."),

    CONVERSION_NOT_FOUND("PRODUCT.CONVERSION_NOT_FOUND", Problem.NOT_FOUND,
            "No unit-of-measure conversion exists with that id for this product."),
    CONVERSION_EXISTS("PRODUCT.CONVERSION_EXISTS", Problem.CONFLICT,
            "This product already has a conversion between these two units."),
    CONVERSION_SAME_UNIT("PRODUCT.CONVERSION_SAME_UNIT", Problem.VALIDATION,
            "A conversion must be between two different units."),
    CONVERSION_FACTOR_NOT_POSITIVE("PRODUCT.CONVERSION_FACTOR_NOT_POSITIVE", Problem.VALIDATION,
            "A conversion factor must be greater than zero."),
    CONVERSION_NOT_DEFINED("PRODUCT.CONVERSION_NOT_DEFINED", Problem.VALIDATION,
            "No unit-of-measure conversion (in either direction) exists for this product between "
                    + "the two units requested."),

    PRICE_NOT_FOUND("PRODUCT.PRICE_NOT_FOUND", Problem.NOT_FOUND,
            "This product has no price set for this organization yet.");

    private final String code;
    private final Problem problem;
    private final String description;

    CatalogError(String code, Problem problem, String description) {
        this.code = code;
        this.problem = problem;
        this.description = description;
    }

    @Override
    public String code() {
        return code;
    }

    @Override
    public Problem problem() {
        return problem;
    }

    @Override
    public String description() {
        return description;
    }
}
