package com.oakebase.accounting.internal.web.response;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * @param asOf    the cutoff the balance was computed at — {@code null} means "everything, now"
 * @param balance Σ(debit − credit); positive is a net debit, negative a net credit
 */
public record AccountBalanceResponse(UUID accountId, Instant asOf, BigDecimal balance) {
}
