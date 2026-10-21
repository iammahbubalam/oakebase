package com.oakebase.purchasing.internal.service;

import com.oakebase.accounting.api.query.AccountDetermination;
import com.oakebase.accounting.api.type.AccountRole;
import com.oakebase.accounting.api.type.PostingContext;
import com.oakebase.accounting.api.view.Determination;
import com.oakebase.platform.api.error.DomainException;
import com.oakebase.purchasing.api.type.PaymentMethod;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.UUID;

import static com.oakebase.purchasing.internal.error.PurchasingError.REQUIRED_ACCOUNT_NOT_CONFIGURED;

/**
 * Every posting site in this module (a {@code GoodsReceipt}, a {@code SupplierInvoice}, a {@code SupplierPayment}, a
 * {@code DirectPurchase}) finds its accounts here, through {@link AccountDetermination} (core plan 43, X1c): the
 * organization's posting rules first, the account mapped to the role when none fits. A role with no account at all is
 * refused with this module's own named error rather than an unhandled empty {@code Optional} - this module cannot post a
 * single document until {@code INVENTORY}/{@code GRNI}/{@code AP_CONTROL}/{@code VAT_INPUT}/{@code BANK}/{@code CASH} are
 * mapped in the chart of accounts - so the responses of the purchasing API are what they always were.
 */
@Component
class RequiredAccounts {

    private final AccountDetermination determination;

    RequiredAccounts(AccountDetermination determination) {
        this.determination = determination;
    }

    /** The account a role means in a situation, and the rule that chose it (null when none did). */
    Determination determine(UUID organizationId, AccountRole role, PostingContext situation) {
        return determination.find(organizationId, role, situation).orElseThrow(() -> new DomainException(
                REQUIRED_ACCOUNT_NOT_CONFIGURED,
                "organization " + organizationId + " has no active account mapped to role " + role,
                Map.of("role", role.name())));
    }

    /** The one account of a role no rule may redirect (a control role: inventory, GRNI, payables, tax). */
    UUID require(UUID organizationId, AccountRole role) {
        return determine(organizationId, role, PostingContext.none()).accountId();
    }

    /**
     * Where a payment by this method is settled: the method's role ({@link PaymentMethod#settlementRole}), steered by the
     * method itself - a wallet per provider, a bank account per channel - when the organization's posting rules say so.
     * A supplier payment carries no place, so the situation is the method alone.
     */
    Determination settlement(UUID organizationId, PaymentMethod method) {
        return determine(organizationId, method.settlementRole(), PostingContext.none().withPaymentMethod(method.name()));
    }
}
