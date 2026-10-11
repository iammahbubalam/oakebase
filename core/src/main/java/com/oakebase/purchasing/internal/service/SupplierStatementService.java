package com.oakebase.purchasing.internal.service;

import com.oakebase.accounting.api.query.SupplierExposureQuery;
import com.oakebase.accounting.api.view.SupplierStatementLine;
import com.oakebase.platform.api.security.AuthorizationService;
import com.oakebase.platform.api.security.ScopeRef;
import com.oakebase.purchasing.internal.permission.PurchasingPermission;
import com.oakebase.purchasing.internal.web.response.SupplierStatementLineResponse;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Plan 13's supplier statement — "what did I buy from this supplier and when, what did I pay and
 * when, which purchase each payment settled." A purchasing-flavored question answered entirely by
 * {@code accounting}'s own published read (rule 4: only {@code api/}, never {@code internal/}),
 * gated the same way every other read in this module is: {@code PURCHASING.READ} at the
 * organization, plus confirming the supplier is real and in-scope before revealing anything about
 * it (rule 16).
 */
@Service
@Transactional(readOnly = true)
public class SupplierStatementService {

    private final SupplierExposureQuery ledger;
    private final PurchasingValidation validation;
    private final AuthorizationService authorization;

    SupplierStatementService(SupplierExposureQuery ledger, PurchasingValidation validation,
                             AuthorizationService authorization) {
        this.ledger = ledger;
        this.validation = validation;
        this.authorization = authorization;
    }

    public List<SupplierStatementLineResponse> statementFor(UUID organizationId, UUID supplierId,
                                                            Instant from, Instant to) {
        authorization.require(PurchasingPermission.READ, ScopeRef.organization(organizationId));
        validation.requireActiveSupplierInOrg(supplierId, organizationId);
        return ledger.statementFor(organizationId, supplierId, from, to).stream()
                .map(SupplierStatementService::toResponse)
                .toList();
    }

    private static SupplierStatementLineResponse toResponse(SupplierStatementLine line) {
        return new SupplierStatementLineResponse(line.occurredAt(), line.documentType(),
                line.documentId(), line.reference(), line.amount(), line.amountOutstanding(),
                line.settledDocumentType(), line.settledDocumentId(), line.runningBalance());
    }
}
