package com.oakebase.purchasing.internal.service;

import com.oakebase.accounting.api.query.LedgerQuery;
import com.oakebase.accounting.api.type.AccountRole;
import com.oakebase.platform.api.error.DomainException;
import com.oakebase.purchasing.api.type.PaymentMethod;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.UUID;

import static com.oakebase.purchasing.internal.error.PurchasingError.REQUIRED_ACCOUNT_NOT_CONFIGURED;

/**
 * Every posting site in this module (a {@code GoodsReceipt}, a {@code SupplierInvoice}, a
 * {@code SupplierPayment}, a {@code DirectPurchase}) resolves its accounts through here and refuses
 * with a named, clean error rather than an unhandled empty {@code Optional} — nothing before this
 * module ever required {@code INVENTORY}/{@code GRNI}/{@code AP_CONTROL}/{@code VAT_INPUT}/
 * {@code BANK}/{@code CASH} to all be mapped in a chart of accounts, and this module cannot post a
 * single document until they are (design review finding: a fresh organization with no seeded chart
 * cannot use this module at all without this check saying so plainly).
 */
@Component
class RequiredAccounts {

    private final LedgerQuery ledger;

    RequiredAccounts(LedgerQuery ledger) {
        this.ledger = ledger;
    }

    UUID require(UUID organizationId, AccountRole role) {
        return ledger.accountFor(organizationId, role)
                .orElseThrow(() -> new DomainException(REQUIRED_ACCOUNT_NOT_CONFIGURED,
                        "organization " + organizationId + " has no active account mapped to role "
                                + role, Map.of("role", role.name())));
    }

    /**
     * {@link PaymentMethod#BANK_TRANSFER}, {@link PaymentMethod#MOBILE_BANKING} and
     * {@link PaymentMethod#CHEQUE} all resolve to {@link AccountRole#BANK} in V1 — a stated
     * simplification (one pooled ledger account per role), not a silent mismatch between what a
     * document records and what the books say. See {@link PaymentMethod}'s own javadoc.
     */
    UUID requireSettlementAccount(UUID organizationId, PaymentMethod method) {
        AccountRole role = method == PaymentMethod.CASH ? AccountRole.CASH : AccountRole.BANK;
        return require(organizationId, role);
    }
}
