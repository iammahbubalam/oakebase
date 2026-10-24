package com.oakebase.accounting.internal.service;

import com.oakebase.accounting.api.query.PaymentTermQuery;
import com.oakebase.accounting.api.view.InstalmentView;
import com.oakebase.accounting.internal.domain.PaymentTerm;
import com.oakebase.accounting.internal.persistence.PaymentTermRepository;
import com.oakebase.platform.api.error.DomainException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static com.oakebase.accounting.internal.error.AccountingError.PAYMENT_TERM_ARCHIVED;
import static com.oakebase.accounting.internal.error.AccountingError.PAYMENT_TERM_NOT_FOUND;

/** The published split of a total by a payment term (core plan 43, X3e). Reads only; joins the caller's transaction. */
@Service
@Transactional(readOnly = true)
class PaymentTermQueryImpl implements PaymentTermQuery {

    private final PaymentTermRepository terms;

    PaymentTermQueryImpl(PaymentTermRepository terms) {
        this.terms = terms;
    }

    @Override
    public List<InstalmentView> schedule(UUID organizationId, UUID paymentTermId, BigDecimal total, LocalDate from) {
        return usable(organizationId, paymentTermId).schedule(total, from);
    }

    @Override
    public LocalDate lastDueOn(UUID organizationId, UUID paymentTermId, LocalDate from) {
        return usable(organizationId, paymentTermId).lastDueOn(from);
    }

    /** An active term of this organization - another organization's is the same "not found" as none. */
    private PaymentTerm usable(UUID organizationId, UUID paymentTermId) {
        PaymentTerm term = terms.findByIdAndOrganizationId(paymentTermId, organizationId)
                .orElseThrow(() -> DomainException.notFound(PAYMENT_TERM_NOT_FOUND, "payment term", paymentTermId));
        if (!term.isActive()) {
            throw DomainException.conflict(PAYMENT_TERM_ARCHIVED, "payment term " + term.getCode() + " is archived");
        }
        return term;
    }
}
