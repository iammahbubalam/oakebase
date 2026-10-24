package com.oakebase.accounting.api.view;

import java.math.BigDecimal;

/** A share of a document's total, falling due this many days after its date (core plan 43, X3e). */
public record PaymentTermLineView(BigDecimal percent, int days) {
}
