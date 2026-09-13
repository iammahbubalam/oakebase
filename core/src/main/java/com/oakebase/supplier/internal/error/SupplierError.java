package com.oakebase.supplier.internal.error;

import com.oakebase.platform.api.error.ErrorCode;
import com.oakebase.platform.api.error.Problem;

/**
 * Everything this module can refuse, in one file. See {@code CatalogError}'s javadoc for why this
 * is enumerable and not published in {@code api} — other modules call the query interfaces, which
 * return {@code Optional}; only HTTP clients see these codes.
 *
 * <p>No code for an invalid {@code supplierKind}/{@code preferredPaymentMethod}/
 * {@code mobileBankingProvider} value — that is a {@code 400} Bean Validation failure at the
 * request boundary, backed by the database {@code CHECK}, the same split {@code catalog}'s
 * enum-shaped fields use (plan 06's "Error codes"): a business-rule code is for something a valid
 * request can still violate, not for "this string isn't one of the allowed values."
 */
public enum SupplierError implements ErrorCode {

    NOT_FOUND("SUPPLIER.NOT_FOUND", Problem.NOT_FOUND,
            "No supplier exists with that id."),
    CODE_TAKEN("SUPPLIER.CODE_TAKEN", Problem.CONFLICT,
            "Another supplier in this organization already uses this code."),
    ORGANIZATION_INACTIVE("SUPPLIER.ORGANIZATION_INACTIVE", Problem.CONFLICT,
            "The organization does not exist or is archived. Both are reported the same way so "
                    + "the response cannot be used to probe for existence."),
    BIN_TAKEN("SUPPLIER.BIN_TAKEN", Problem.CONFLICT,
            "Another supplier in this organization already uses this BIN."),
    ADDRESS_NOT_FOUND("SUPPLIER.ADDRESS_NOT_FOUND", Problem.NOT_FOUND,
            "No address exists with that id for this supplier."),
    CONTACT_NOT_FOUND("SUPPLIER.CONTACT_NOT_FOUND", Problem.NOT_FOUND,
            "No contact exists with that id for this supplier.");

    private final String code;
    private final Problem problem;
    private final String description;

    SupplierError(String code, Problem problem, String description) {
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
