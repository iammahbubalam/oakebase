package com.oakebase.accounting.internal.service.command;

import com.oakebase.accounting.internal.domain.PaymentTerm;
import com.oakebase.shared.Code;

import java.util.List;
import java.util.UUID;

/** Create a payment term: how a document falls due, as a list of instalments. */
public record CreatePaymentTermCommand(UUID organizationId, Code code, String name, List<PaymentTerm.TermLine> lines) {
}
