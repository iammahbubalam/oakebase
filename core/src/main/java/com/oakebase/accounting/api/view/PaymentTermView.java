package com.oakebase.accounting.api.view;

import com.oakebase.shared.Code;
import com.oakebase.shared.LifecycleStatus;

import java.util.List;
import java.util.UUID;

/**
 * A payment term: how an invoice or a bill falls due (core plan 43, X3e).
 *
 * @param lines the instalments in due order; their percents add up to 100
 */
public record PaymentTermView(UUID id, UUID organizationId, Code code, String name, LifecycleStatus status, long version,
                              List<PaymentTermLineView> lines) {
}
