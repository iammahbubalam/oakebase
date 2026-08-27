package com.oakebase.organization.internal.error;

import com.oakebase.platform.api.error.ErrorCode;
import com.oakebase.platform.api.error.Problem;

/**
 * Everything this module can refuse, in one file.
 *
 * <p>Enumerable on purpose: a reader can see the complete set of failures without grepping throw
 * sites, and a client can be handed the list as documentation.
 *
 * <p>Not published in {@code api}. Other modules have no reason to branch on these — they call
 * the query interfaces, which return {@code Optional}. Only HTTP clients see the codes.
 */
public enum OrganizationError implements ErrorCode {

    ORGANIZATION_NOT_FOUND("ORGANIZATION.NOT_FOUND", Problem.NOT_FOUND,
            "No organization exists with that id."),
    ORGANIZATION_CODE_TAKEN("ORGANIZATION.CODE_TAKEN", Problem.CONFLICT,
            "Another organization already uses this code. Codes are unique system-wide and cannot be changed once set."),
    ORGANIZATION_HAS_ACTIVE_BRANCHES("ORGANIZATION.HAS_ACTIVE_BRANCHES", Problem.CONFLICT,
            "The organization still has active branches. Archive them before archiving the organization."),
    ORGANIZATION_HAS_ACTIVE_WAREHOUSES("ORGANIZATION.HAS_ACTIVE_WAREHOUSES", Problem.CONFLICT,
            "The organization still has active warehouses. Archive them before archiving the organization."),

    BRANCH_NOT_FOUND("BRANCH.NOT_FOUND", Problem.NOT_FOUND,
            "No branch exists with that id."),
    BRANCH_CODE_TAKEN("BRANCH.CODE_TAKEN", Problem.CONFLICT,
            "Another branch in this organization already uses this code. Codes are unique per organization."),
    BRANCH_ORGANIZATION_INACTIVE("BRANCH.ORGANIZATION_INACTIVE", Problem.CONFLICT,
            "The organization does not exist or is archived. Both are reported the same way so the response cannot be used to probe for existence."),

    WAREHOUSE_NOT_FOUND("WAREHOUSE.NOT_FOUND", Problem.NOT_FOUND,
            "No warehouse exists with that id."),
    WAREHOUSE_CODE_TAKEN("WAREHOUSE.CODE_TAKEN", Problem.CONFLICT,
            "Another warehouse in this organization already uses this code. Codes are unique per organization."),
    WAREHOUSE_ORGANIZATION_INACTIVE("WAREHOUSE.ORGANIZATION_INACTIVE", Problem.CONFLICT,
            "The organization does not exist or is archived.");

    private final String code;
    private final Problem problem;
    private final String description;

    OrganizationError(String code, Problem problem, String description) {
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
