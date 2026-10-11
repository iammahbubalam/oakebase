package com.oakebase.accounting.api.view;

import org.jspecify.annotations.Nullable;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * @param asOf    the cutoff the balance was computed at — {@code null} means "everything, now"
 * @param balance Σ(debit − credit); positive is a net debit, negative a net credit
 */
public record AccountBalanceView(UUID accountId, @Nullable Instant asOf, BigDecimal balance) {
}
