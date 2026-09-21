package com.oakebase.sales.internal.service;

import com.oakebase.accounting.api.query.LedgerQuery;
import com.oakebase.accounting.api.type.AccountRole;
import com.oakebase.platform.api.error.DomainException;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.UUID;

import static com.oakebase.sales.internal.error.SalesError.REQUIRED_ACCOUNT_NOT_CONFIGURED;

/**
 * Mirrors {@code purchasing.RequiredAccounts} exactly — every posting site in this module
 * ({@code Delivery}, {@code SalesInvoice}, {@code CustomerReceipt}) resolves its accounts through
 * here and refuses with a named, clean error rather than an unhandled empty {@code Optional}.
 * Named {@code SalesRequiredAccounts}, not the bare {@code RequiredAccounts} its
 * {@code purchasing} twin uses — both are package-private {@code @Component}s in the same
 * application context, and Spring's default bean name is the simple class name; identical names
 * in different packages still collide there ({@code ConflictingBeanDefinitionException}).
 *
 * <p>{@code requireSettlementAccount} (a {@code sales.api.type.PaymentMethod} → {@code BANK}/
 * {@code CASH} lookup, mirroring {@code purchasing.RequiredAccounts}'s own) is added with the
 * {@code CustomerReceipt} slice, once that enum exists — nothing here needs it yet.
 */
@Component
class SalesRequiredAccounts {

    private final LedgerQuery ledger;

    SalesRequiredAccounts(LedgerQuery ledger) {
        this.ledger = ledger;
    }

    UUID require(UUID organizationId, AccountRole role) {
        return ledger.accountFor(organizationId, role)
                .orElseThrow(() -> new DomainException(REQUIRED_ACCOUNT_NOT_CONFIGURED,
                        "organization " + organizationId + " has no active account mapped to role "
                                + role, Map.of("role", role.name())));
    }
}
