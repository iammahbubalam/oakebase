package com.oakebase.accounting.internal.domain;

import com.oakebase.accounting.api.type.AccountRole;
import com.oakebase.accounting.api.type.AccountType;
import com.oakebase.accounting.api.type.NormalBalance;
import com.oakebase.accounting.api.type.PostingRestriction;
import com.oakebase.accounting.api.type.SourceDocType;
import com.oakebase.platform.api.error.DomainException;
import com.oakebase.platform.api.jpa.LifecycleEntity;
import com.oakebase.shared.Code;
import com.oakebase.shared.Text;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import java.util.Objects;
import java.util.UUID;

import static com.oakebase.accounting.internal.error.AccountingError.ACCOUNT_SYSTEM_ONLY;
import static com.oakebase.accounting.internal.error.AccountingError.CONTROL_ADJUSTMENT_NEEDS_PARTY;

/**
 * One line of the chart of accounts. Master data — an immutable {@link Code}, an active/archived
 * lifecycle, {@code @Version} — so it extends {@link LifecycleEntity}.
 *
 * <p>Named {@code LedgerAccount}, not {@code Account}: {@code identity} already owns an
 * {@code Account} entity (a user login), and JPA entity names are the bare simple name regardless
 * of schema — two {@code Account} entities collide at boot.
 *
 * <p>{@code accountType} and {@code normalBalance} are fixed at creation and never change: an
 * account that has been posted to cannot switch sides or roots without corrupting every report
 * built on it. {@code name}, {@code parentId}, {@code postable} and {@code role} are editable.
 *
 * <p>A control account (see {@link AccountRole#isControl()}) is {@link PostingRestriction#SYSTEM_ONLY}: a manual journal
 * entry may not post to it (core plan 43, X0), and it stays that way even if its role is later changed - a rule that
 * could be switched off by re-mapping the role would be no rule. The database sets the same flag in a trigger, so
 * that no write can leave a control account unflagged. The <em>refusals</em> live in two places: the manual journal
 * path ({@link #requireManuallyPostable}) and the posting engine ({@link #requirePostableFrom}), which keeps
 * inventory to the documents that move stock whoever chose the account (a tax code can name any account id).
 *
 * <p>{@code parentId} being same-organization, and archiving being refused while journal lines
 * reference the account, are cross-aggregate checks — they live in {@code AccountService}, not
 * here.
 */
@Entity
@Table(name = "account", schema = "accounting")
public class LedgerAccount extends LifecycleEntity {

    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    @Column(name = "name", nullable = false, length = 200)
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(name = "account_type", nullable = false, length = 20, updatable = false)
    private AccountType accountType;

    @Enumerated(EnumType.STRING)
    @Column(name = "normal_balance", nullable = false, length = 10, updatable = false)
    private NormalBalance normalBalance;

    @Column(name = "parent_id")
    private UUID parentId;

    @Column(name = "is_postable", nullable = false)
    private boolean postable;

    @Enumerated(EnumType.STRING)
    @Column(name = "role", length = 40)
    private AccountRole role;

    @Enumerated(EnumType.STRING)
    @Column(name = "posting_restriction", nullable = false, length = 20)
    private PostingRestriction postingRestriction = PostingRestriction.ANY;

    protected LedgerAccount() {
    }

    private LedgerAccount(UUID organizationId, Code code, String name, AccountType accountType,
                          NormalBalance normalBalance, UUID parentId, boolean postable,
                          AccountRole role) {
        super(code);
        this.organizationId = Objects.requireNonNull(organizationId, "organizationId");
        this.accountType = Objects.requireNonNull(accountType, "accountType");
        this.normalBalance = normalBalance == null ? accountType.defaultNormalBalance() : normalBalance;
        apply(name, parentId, postable, role);
    }

    /**
     * @param normalBalance {@code null} takes the type's default; a non-null value is accepted as
     *                      given, so a contra account (Accumulated Depreciation, Drawings) can
     *                      carry the opposite of its type's usual side.
     */
    public static LedgerAccount create(UUID organizationId, Code code, String name,
                                       AccountType accountType, NormalBalance normalBalance,
                                       UUID parentId, boolean postable, AccountRole role) {
        return new LedgerAccount(organizationId, code, name, accountType, normalBalance, parentId,
                postable, role);
    }

    public void update(String name, UUID parentId, boolean postable, AccountRole role) {
        requireActive();
        apply(name, parentId, postable, role);
    }

    private void apply(String name, UUID parentId, boolean postable, AccountRole role) {
        this.name = Text.required(name, "name");
        this.parentId = parentId;
        this.postable = postable;
        this.role = role;
        if (role != null && role.isControl()) {
            // Only ever tightens: clearing or changing the role later never reopens the account to manual journals.
            this.postingRestriction = PostingRestriction.SYSTEM_ONLY;
        }
    }

    /**
     * Whether a manual journal line may post to this account, and what it must carry if it may (core plan 43, X0).
     * Ordinary accounts: always. Receivables and payables: yes, but only naming the party of the right kind, so the
     * adjustment lands in a party's ledger and not on the anonymous control balance (that the party exists is trusted
     * here; the party contract of plan 43, X3 will check it) - the caller separately checks the {@code ACCOUNTING.CONTROL_ADJUST} permission
     * ({@link #isAdjustableControl()}). Every other control account, inventory above all, never: its balance is
     * the sum of movements that only the owning flow makes, which is what keeps stock value equal to the ledger.
     *
     * @throws DomainException {@code ACCOUNT_SYSTEM_ONLY}, or {@code CONTROL_ADJUSTMENT_NEEDS_PARTY} when the party is missing or of
     *                         the wrong kind
     */
    public void requireManuallyPostable(UUID customerId, UUID supplierId) {
        if (postingRestriction == PostingRestriction.ANY) {
            return;
        }
        if (role == AccountRole.AR_CONTROL) {
            if (customerId == null || supplierId != null) {
                throw new DomainException(CONTROL_ADJUSTMENT_NEEDS_PARTY,
                        "a manual line on receivable account " + getCode() + " must name a customer (customerId), "
                                + "and no supplier, so that customer's ledger stays whole");
            }
            return;
        }
        if (role == AccountRole.AP_CONTROL) {
            if (supplierId == null || customerId != null) {
                throw new DomainException(CONTROL_ADJUSTMENT_NEEDS_PARTY,
                        "a manual line on payable account " + getCode() + " must name a supplier (supplierId), "
                                + "and no customer, so that supplier's ledger stays whole");
            }
            return;
        }
        throw new DomainException(ACCOUNT_SYSTEM_ONLY, "account " + getCode() + " (" + describeControl()
                + ") is posted only by the flow that owns it; a manual journal entry cannot post to it");
    }

    /**
     * Whether a document of this type may post to this account (core plan 43, X0) - the posting engine's half of the
     * rule, which holds whatever chose the account. Inventory is posted only by documents that move stock: that is what
     * keeps stock value equal to the ledger by construction. A control account whose role has since been cleared has no
     * owning flow left and takes nothing. Other control accounts are left to the owning flows until account
     * determination (plan 43, X1) validates every rule's account against its role.
     *
     * @throws DomainException {@code ACCOUNT_SYSTEM_ONLY}
     */
    public void requirePostableFrom(String sourceDocType) {
        if (postingRestriction == PostingRestriction.ANY) {
            return;
        }
        boolean orphan = role == null;
        boolean stockOutsideAStockDocument = role == AccountRole.INVENTORY && !SourceDocType.movesStock(sourceDocType);
        if (orphan || stockOutsideAStockDocument) {
            throw new DomainException(ACCOUNT_SYSTEM_ONLY, "account " + getCode() + " (" + describeControl()
                    + ") cannot be posted to by a " + sourceDocType + " entry");
        }
    }

    /** True for the two control accounts a manual line may adjust - with the permission, naming the party. */
    public boolean isAdjustableControl() {
        return postingRestriction == PostingRestriction.SYSTEM_ONLY
                && (role == AccountRole.AR_CONTROL || role == AccountRole.AP_CONTROL);
    }

    private String describeControl() {
        if (role == null) {
            return "it was a control account";
        }
        return switch (role) {
            case INVENTORY -> "stock value changes only through stock movements";
            case GRNI -> "goods received not invoiced, cleared only by goods receipts and supplier invoices";
            case VAT_INPUT, VAT_OUTPUT -> "tax, posted only by invoices";
            default -> "a control account";
        };
    }

    public UUID getOrganizationId() {
        return organizationId;
    }

    public String getName() {
        return name;
    }

    public AccountType getAccountType() {
        return accountType;
    }

    public NormalBalance getNormalBalance() {
        return normalBalance;
    }

    public UUID getParentId() {
        return parentId;
    }

    public boolean isPostable() {
        return postable;
    }

    public AccountRole getRole() {
        return role;
    }

    public PostingRestriction getPostingRestriction() {
        return postingRestriction;
    }

    @Override
    protected String describe() {
        return "account " + getCode();
    }
}
