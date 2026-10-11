package com.oakebase.sales.internal.service;

import com.oakebase.accounting.api.query.CustomerExposureQuery;
import com.oakebase.accounting.api.view.CustomerStatementLine;
import com.oakebase.platform.api.security.AuthorizationService;
import com.oakebase.platform.api.security.ScopeRef;
import com.oakebase.sales.internal.permission.SalesPermission;
import com.oakebase.sales.internal.web.view.CustomerStatementLineResponse;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Plan 14's customer statement — "what did I sell to this customer and when, what did they pay and
 * when, which sale each receipt settled." A sales-flavored question answered entirely by
 * {@code accounting}'s own published read (rule 4: only {@code api/}, never {@code internal/}),
 * gated the same way every other read in this module is: {@code SALES.READ} at the organization,
 * plus confirming the customer is real and in-scope before revealing anything about it (rule 16).
 * Mirrors {@code purchasing.SupplierStatementService} exactly.
 */
@Service
@Transactional(readOnly = true)
public class CustomerStatementService {

    private final CustomerExposureQuery ledger;
    private final SalesValidation validation;
    private final AuthorizationService authorization;

    CustomerStatementService(CustomerExposureQuery ledger, SalesValidation validation,
                             AuthorizationService authorization) {
        this.ledger = ledger;
        this.validation = validation;
        this.authorization = authorization;
    }

    public List<CustomerStatementLineResponse> statementFor(UUID organizationId, UUID customerId,
                                                             Instant from, Instant to) {
        authorization.require(SalesPermission.READ, ScopeRef.organization(organizationId));
        validation.requireCustomerInOrg(customerId, organizationId);
        return ledger.customerStatementFor(organizationId, customerId, from, to).stream()
                .map(CustomerStatementService::toResponse)
                .toList();
    }

    private static CustomerStatementLineResponse toResponse(CustomerStatementLine line) {
        return new CustomerStatementLineResponse(line.occurredAt(), line.documentType(),
                line.documentId(), line.reference(), line.amount(), line.amountOutstanding(),
                line.settledDocumentType(), line.settledDocumentId(), line.runningBalance());
    }
}
