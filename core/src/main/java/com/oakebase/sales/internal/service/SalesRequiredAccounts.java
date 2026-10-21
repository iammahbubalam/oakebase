package com.oakebase.sales.internal.service;

import com.oakebase.accounting.api.query.AccountDetermination;
import com.oakebase.accounting.api.type.AccountRole;
import com.oakebase.accounting.api.type.PostingContext;
import com.oakebase.accounting.api.view.Determination;
import com.oakebase.catalog.api.query.ProductQuery;
import com.oakebase.platform.api.error.DomainException;
import com.oakebase.sales.api.type.PaymentMethod;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static com.oakebase.sales.internal.error.SalesError.REQUIRED_ACCOUNT_NOT_CONFIGURED;

/**
 * Every posting site in this module ({@code Delivery}, {@code SalesInvoice}, {@code CustomerReceipt}) finds its accounts
 * here, through {@link AccountDetermination} (core plan 43, X1c): the organization's posting rules first, the account
 * mapped to the role when none fits. A role with no account at all is refused with this module's own named error rather
 * than an unhandled empty {@code Optional}, so the responses of the sales API are what they always were.
 *
 * <p>Named {@code SalesRequiredAccounts}, not the bare {@code RequiredAccounts} its {@code purchasing} twin uses - both are
 * package-private {@code @Component}s in the same application context, and Spring's default bean name is the simple class
 * name; identical names in different packages still collide there ({@code ConflictingBeanDefinitionException}).
 */
@Component
class SalesRequiredAccounts {

    private final AccountDetermination determination;
    private final ProductQuery products;

    SalesRequiredAccounts(AccountDetermination determination, ProductQuery products) {
        this.determination = determination;
        this.products = products;
    }

    /** The account a role means in a situation, and the rule that chose it (null when none did). */
    Determination determine(UUID organizationId, AccountRole role, PostingContext situation) {
        return determination.find(organizationId, role, situation).orElseThrow(() -> notConfigured(organizationId, role));
    }

    private static DomainException notConfigured(UUID organizationId, AccountRole role) {
        return new DomainException(REQUIRED_ACCOUNT_NOT_CONFIGURED,
                "organization " + organizationId + " has no active account mapped to role " + role,
                Map.of("role", role.name()));
    }

    /** The one account of a role no rule may redirect (a control role), or a role looked up outside any situation. */
    UUID require(UUID organizationId, AccountRole role) {
        return determine(organizationId, role, PostingContext.none()).accountId();
    }

    /** Where a payment by this method is settled, in this situation: the method's role, steered by the method itself and the place. */
    Determination settlement(UUID organizationId, PaymentMethod method, PostingContext situation) {
        return determine(organizationId, method.settlementRole(), situation.withPaymentMethod(method.name()));
    }

    /** One slice of a document that belongs to one product, with the amount it carries. */
    record Part(UUID productId, BigDecimal amount) {
    }

    /** What lands on one chosen account: the account, the rule that chose it, and the sum of the parts that chose it. */
    record Share(Determination account, BigDecimal amount) {
    }

    /**
     * Splits a document's parts by the account the rules choose for each part's product category, summing the parts that
     * choose the same account. With no rule every part chooses the role's one account, so the result is one share holding the
     * whole amount - exactly the single line the document always posted. The shares appear in the order their accounts were
     * first chosen, and together they add up to the parts exactly (each part is already a money amount).
     *
     * <p>A share that sums to nothing is left out: a zero-cost product or a free line posts no line of its own (the ledger
     * refuses a line with neither a debit nor a credit), and what the others carry is the document's whole amount. The
     * callers return early for a document that totals nothing, so at least one share always remains.
     *
     * <p>The rules are read once for the whole document, however many categories its lines fall in.
     *
     * @param base the situation of the document (its place and the org unit it was stamped with); the product's category is
     *             added for each part
     */
    List<Share> split(UUID organizationId, AccountRole role, PostingContext base, Collection<Part> parts) {
        Map<UUID, UUID> categories = products.categoriesOf(parts.stream().map(Part::productId).distinct().toList());
        // One situation per distinct category (null = no category), asked about together.
        Map<UUID, PostingContext> situations = new LinkedHashMap<>();
        for (Part part : parts) {
            UUID category = categories.get(part.productId());
            situations.computeIfAbsent(category, base::withProductCategory);
        }
        Map<PostingContext, Optional<Determination>> found = determination.findAll(organizationId, role, situations.values());

        Map<AccountKey, Determination> accounts = new LinkedHashMap<>();
        Map<AccountKey, BigDecimal> sums = new LinkedHashMap<>();
        for (Part part : parts) {
            Determination chosen = found.get(situations.get(categories.get(part.productId()))).orElseThrow(() ->
                    notConfigured(organizationId, role));
            AccountKey key = new AccountKey(chosen.accountId(), chosen.ruleId());
            accounts.putIfAbsent(key, chosen);
            sums.merge(key, part.amount(), BigDecimal::add);
        }
        List<Share> shares = new ArrayList<>();
        sums.forEach((key, amount) -> {
            if (amount.signum() != 0) {
                shares.add(new Share(accounts.get(key), amount));
            }
        });
        return shares;
    }

    private record AccountKey(UUID accountId, UUID ruleId) {
    }
}
