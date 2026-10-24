package com.oakebase.accounting.api.view;

import java.math.BigDecimal;
import java.time.LocalDate;

/** One instalment of a document's total: this much, falling due on that day (core plan 43, X3e). */
public record InstalmentView(LocalDate dueOn, BigDecimal amount) {
}
