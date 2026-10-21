package com.oakebase.accounting.internal.domain;

import com.oakebase.accounting.api.type.AccountRole;
import com.oakebase.accounting.api.type.PostingContext;
import com.oakebase.accounting.api.type.PostingRestriction;
import com.oakebase.platform.api.error.CommonError;
import com.oakebase.platform.api.error.DomainException;
import com.oakebase.platform.api.jpa.AuditableEntity;
import com.oakebase.shared.LifecycleStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import java.util.Objects;
import java.util.UUID;

import static com.oakebase.accounting.internal.error.AccountingError.POSTING_RULE_ACCOUNT_UNSUITABLE;
import static com.oakebase.accounting.internal.error.AccountingError.POSTING_RULE_CONDITION_NOT_APPLICABLE;
import static com.oakebase.accounting.internal.error.AccountingError.POSTING_RULE_NEEDS_CONDITION;
import static com.oakebase.accounting.internal.error.AccountingError.POSTING_RULE_ROLE_NOT_RULEABLE;

/**
 * "For this role, in this situation, post to that account" (core plan 43, X1). The situation is any combination of a
 * location, an org unit, a product category, a payment method and a reason; the most specific matching rule wins
 * (see {@code AccountDeterminationImpl}). With no rule, the account mapped to the role is used, so a rule only ever
 * <em>redirects</em>.
 *
 * <p>Role, organization and conditions are fixed at creation: changing where a rule applies is a different rule, so the
 * history of "why did this line post there" never rewrites itself. Only the account can be changed, and the rule archived
 * and activated. Control roles take no rules - their balance is the sum of a sub-ledger and each keeps its one account.
 *
 * <p>That the location and org unit exist in the organization and that no other active rule sets the same conditions are
 * cross-aggregate checks - they live in {@code PostingRuleService}. What an account must be to take a rule is this
 * class's to say: {@link #unsuitability}.
 */
@Entity
@Table(name = "posting_rule", schema = "accounting")
public class PostingRule extends AuditableEntity {

    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    @Enumerated(EnumType.STRING)
    @Column(name = "role", nullable = false, length = 40, updatable = false)
    private AccountRole role;

    @Column(name = "location_id", updatable = false)
    private UUID locationId;

    @Column(name = "org_unit_id", updatable = false)
    private UUID orgUnitId;

    @Column(name = "product_category_id", updatable = false)
    private UUID productCategoryId;

    @Column(name = "payment_method", length = 40, updatable = false)
    private String paymentMethod;

    @Column(name = "reason_code", length = 40, updatable = false)
    private String reasonCode;

    @Column(name = "account_id", nullable = false)
    private UUID accountId;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private LifecycleStatus status = LifecycleStatus.ACTIVE;

    protected PostingRule() {
    }

    private PostingRule(UUID organizationId, AccountRole role, PostingContext conditions, UUID accountId) {
        this.organizationId = Objects.requireNonNull(organizationId, "organizationId");
        this.role = Objects.requireNonNull(role, "role");
        this.locationId = conditions.locationId();
        this.orgUnitId = conditions.orgUnitId();
        this.productCategoryId = conditions.productCategoryId();
        this.paymentMethod = conditions.paymentMethod();
        this.reasonCode = conditions.reasonCode();
        this.accountId = Objects.requireNonNull(accountId, "accountId");
    }

    /**
     * @throws DomainException {@code POSTING_RULE_ROLE_NOT_RULEABLE} for a control role, {@code POSTING_RULE_NEEDS_CONDITION}
     *                         when no condition is named, {@code POSTING_RULE_ACCOUNT_UNSUITABLE} when the account cannot take it
     */
    public static PostingRule create(UUID organizationId, AccountRole role, PostingContext conditions,
                                     LedgerAccount account) {
        Objects.requireNonNull(role, "role");
        Objects.requireNonNull(conditions, "conditions");
        if (role.isControl()) {
            throw new DomainException(POSTING_RULE_ROLE_NOT_RULEABLE,
                    "role " + role + " is a control role and keeps its one account; it takes no posting rules");
        }
        if (conditions.isEmpty()) {
            throw new DomainException(POSTING_RULE_NEEDS_CONDITION,
                    "a rule for " + role + " names no condition; the default is the account mapped to the role");
        }
        java.util.Set<String> unused = new java.util.TreeSet<>(conditions.asConditions().keySet());
        unused.removeAll(role.ruleConditions());
        if (!unused.isEmpty()) {
            throw new DomainException(POSTING_RULE_CONDITION_NOT_APPLICABLE,
                    "a " + role + " posting is never chosen by " + String.join(", ", unused) + " - it can use "
                            + String.join(", ", new java.util.TreeSet<>(role.ruleConditions())));
        }
        requireSuitable(organizationId, role, account);
        return new PostingRule(organizationId, role, conditions, account.getId());
    }

    /** Points the rule at another account, which must be as suitable as the first. */
    public void changeAccount(LedgerAccount account) {
        requireActive();
        requireSuitable(organizationId, role, account);
        this.accountId = account.getId();
    }

    /**
     * What an account must be to take a rule for {@code role}: in the organization, active, postable, of the type the role
     * needs, and not a system-only control account (a rule must not turn a control account into a general destination).
     *
     * @throws DomainException {@code POSTING_RULE_ACCOUNT_UNSUITABLE}, naming what is wrong
     */
    public static void requireSuitable(UUID organizationId, AccountRole role, LedgerAccount account) {
        String problem = unsuitability(organizationId, role, account);
        if (problem != null) {
            throw new DomainException(POSTING_RULE_ACCOUNT_UNSUITABLE,
                    "account " + account.getCode() + " cannot take a " + role + " rule: " + problem);
        }
    }

    /** Why the account cannot take a rule for the role, or {@code null} when it can - also asked when a rule is applied. */
    public static String unsuitability(UUID organizationId, AccountRole role, LedgerAccount account) {
        Objects.requireNonNull(account, "account");
        if (!organizationId.equals(account.getOrganizationId())) {
            return "it belongs to another organization";
        }
        if (account.getStatus() != LifecycleStatus.ACTIVE) {
            return "it is archived";
        }
        if (!account.isPostable()) {
            return "it is a heading, not a postable account";
        }
        if (account.getAccountType() != role.expectedType()) {
            return "a " + role + " account must be " + role.expectedType() + ", it is " + account.getAccountType();
        }
        if (account.getPostingRestriction() == PostingRestriction.SYSTEM_ONLY) {
            return "it is a system-only control account";
        }
        return null;
    }

    public void archive() {
        if (status == LifecycleStatus.ARCHIVED) {
            throw new DomainException(CommonError.ALREADY_ARCHIVED, "posting rule " + getId() + " is already archived");
        }
        status = LifecycleStatus.ARCHIVED;
    }

    public void activate() {
        requireNotActive();
        status = LifecycleStatus.ACTIVE;
    }

    /** The first question of an activation, asked before the account and the other rules are looked at. */
    public void requireNotActive() {
        if (status == LifecycleStatus.ACTIVE) {
            throw new DomainException(CommonError.ALREADY_ACTIVE, "posting rule " + getId() + " is already active");
        }
    }

    private void requireActive() {
        if (status != LifecycleStatus.ACTIVE) {
            throw new DomainException(CommonError.ARCHIVED, "posting rule " + getId() + " is archived");
        }
    }

    /** The conditions this rule sets, in the same shape a posting site describes its situation. */
    public PostingContext conditions() {
        return new PostingContext(locationId, orgUnitId, productCategoryId, paymentMethod, reasonCode);
    }

    public UUID getOrganizationId() {
        return organizationId;
    }

    public AccountRole getRole() {
        return role;
    }

    public UUID getAccountId() {
        return accountId;
    }

    public LifecycleStatus getStatus() {
        return status;
    }

    public boolean isActive() {
        return status.isActive();
    }
}
