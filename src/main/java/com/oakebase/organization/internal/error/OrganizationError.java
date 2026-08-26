package com.oakebase.organization.internal.service;

import com.oakebase.platform.api.ErrorCode;
import com.oakebase.platform.api.Problem;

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

    ORGANIZATION_NOT_FOUND("ORGANIZATION.NOT_FOUND", Problem.NOT_FOUND),
    ORGANIZATION_CODE_TAKEN("ORGANIZATION.CODE_TAKEN", Problem.CONFLICT),
    ORGANIZATION_HAS_ACTIVE_BRANCHES("ORGANIZATION.HAS_ACTIVE_BRANCHES", Problem.CONFLICT),

    BRANCH_NOT_FOUND("BRANCH.NOT_FOUND", Problem.NOT_FOUND),
    BRANCH_CODE_TAKEN("BRANCH.CODE_TAKEN", Problem.CONFLICT),
    BRANCH_ORGANIZATION_INACTIVE("BRANCH.ORGANIZATION_INACTIVE", Problem.CONFLICT),
    BRANCH_HAS_ACTIVE_WAREHOUSES("BRANCH.HAS_ACTIVE_WAREHOUSES", Problem.CONFLICT),

    WAREHOUSE_NOT_FOUND("WAREHOUSE.NOT_FOUND", Problem.NOT_FOUND),
    WAREHOUSE_CODE_TAKEN("WAREHOUSE.CODE_TAKEN", Problem.CONFLICT),
    WAREHOUSE_BRANCH_INACTIVE("WAREHOUSE.BRANCH_INACTIVE", Problem.CONFLICT);

    private final String code;
    private final Problem problem;

    OrganizationError(String code, Problem problem) {
        this.code = code;
        this.problem = problem;
    }

    @Override
    public String code() {
        return code;
    }

    @Override
    public Problem problem() {
        return problem;
    }
}
