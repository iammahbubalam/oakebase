package com.oakebase.sales.internal.service;

import com.oakebase.accounting.api.query.LedgerQuery;
import com.oakebase.accounting.api.type.AccountRole;
import com.oakebase.platform.api.error.DomainException;
import com.oakebase.sales.api.type.PaymentMethod;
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

    /** {@link PaymentMethod#BANK_TRANSFER}, {@link PaymentMethod#MOBILE_BANKING} and
     *  {@link PaymentMethod#CHEQUE} all resolve to {@link AccountRole#BANK} in V1 — a stated
     *  simplification (one pooled ledger account per role), mirrors
     *  {@code purchasing.RequiredAccounts.requireSettlementAccount}'s own. */
    UUID requireSettlementAccount(UUID organizationId, PaymentMethod method) {
        AccountRole role = method == PaymentMethod.CASH ? AccountRole.CASH : AccountRole.BANK;
        return require(organizationId, role);
    }
}
