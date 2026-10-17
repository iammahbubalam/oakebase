package com.oakebase.customer.internal.error;

import com.oakebase.platform.api.error.ErrorCode;
import com.oakebase.platform.api.error.Problem;

/**
 * Everything this module can refuse, in one file. See {@code SupplierError}'s javadoc for why this
 * is enumerable and not published in {@code api}.
 *
 * <p>No code for an invalid {@code stage}/{@code source}/{@code interactionType} enum value — a
 * {@code 400} Bean Validation failure at the request boundary, backed by the database
 * {@code CHECK}. {@code INVALID_STAGE_TRANSITION} is different: the value itself is always valid,
 * it is the transition from the current stage that may not be.
 */
public enum CustomerError implements ErrorCode {

    NOT_FOUND("CUSTOMER.NOT_FOUND", Problem.NOT_FOUND,
            "No customer exists with that id."),
    CODE_TAKEN("CUSTOMER.CODE_TAKEN", Problem.CONFLICT,
            "Another customer in this organization already uses this code."),
    ORGANIZATION_INACTIVE("CUSTOMER.ORGANIZATION_INACTIVE", Problem.CONFLICT,
            "The organization does not exist or is archived. Both are reported the same way so "
                    + "the response cannot be used to probe for existence."),
    BIN_TAKEN("CUSTOMER.BIN_TAKEN", Problem.CONFLICT,
            "Another customer in this organization already uses this BIN."),
    EXTERNAL_REFERENCE_TAKEN("CUSTOMER.EXTERNAL_REFERENCE_TAKEN", Problem.CONFLICT,
            "Another customer in this organization already uses this external reference — a "
                    + "sync should treat this as the existing customer, not create a new one."),
    PHONE_TAKEN("CUSTOMER.PHONE_TAKEN", Problem.CONFLICT,
            "Another customer in this organization already has this phone number."),
    PHONE_INVALID("CUSTOMER.PHONE_INVALID", Problem.VALIDATION,
            "The phone number must be 6 to 15 digits, optionally starting with '+'."),
    INVALID_STAGE_TRANSITION("CUSTOMER.INVALID_STAGE_TRANSITION", Problem.CONFLICT,
            "This stage change is not legal from the customer's current stage."),
    GEO_POINT_INVALID("CUSTOMER.GEO_POINT_INVALID", Problem.UNPROCESSABLE,
            "The map location is not usable: latitude must be between -90 and 90 and longitude between -180 and "
                    + "180, both are required together, (0, 0) is refused as the usual sign of a missing "
                    + "location, and the accuracy must be between 0 and 100000 metres."),
    ADDRESS_NOT_FOUND("CUSTOMER.ADDRESS_NOT_FOUND", Problem.NOT_FOUND,
            "No address exists with that id for this customer."),
    CONTACT_NOT_FOUND("CUSTOMER.CONTACT_NOT_FOUND", Problem.NOT_FOUND,
            "No contact exists with that id for this customer."),
    INTERACTION_NOT_FOUND("CUSTOMER.INTERACTION_NOT_FOUND", Problem.NOT_FOUND,
            "No interaction exists with that id for this customer.");

    private final String code;
    private final Problem problem;
    private final String description;

    CustomerError(String code, Problem problem, String description) {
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
