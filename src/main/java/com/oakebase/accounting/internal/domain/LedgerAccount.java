package com.oakebase.accounting.internal.domain;

import com.oakebase.accounting.api.type.AccountRole;
import com.oakebase.accounting.api.type.AccountType;
import com.oakebase.accounting.api.type.NormalBalance;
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

    @Override
    protected String describe() {
        return "account " + getCode();
    }
}
