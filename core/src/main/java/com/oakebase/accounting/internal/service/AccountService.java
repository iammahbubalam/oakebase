package com.oakebase.accounting.internal.service;

import com.oakebase.accounting.api.type.AccountRole;
import com.oakebase.accounting.api.view.AccountView;
import com.oakebase.accounting.internal.domain.LedgerAccount;
import com.oakebase.accounting.internal.permission.AccountingPermission;
import com.oakebase.accounting.internal.persistence.JournalLineRepository;
import com.oakebase.accounting.internal.persistence.PostingRuleRepository;
import com.oakebase.accounting.internal.persistence.LedgerAccountRepository;
import com.oakebase.accounting.internal.service.command.CreateAccountCommand;
import com.oakebase.accounting.internal.service.command.UpdateAccountCommand;
import com.oakebase.organization.api.query.OrganizationQuery;
import com.oakebase.platform.api.audit.AuditLog;
import com.oakebase.platform.api.error.DomainException;
import com.oakebase.platform.api.idempotency.IdempotencyGuard;
import com.oakebase.platform.api.idempotency.IdempotentResult;
import com.oakebase.platform.api.security.AuthorizationService;
import com.oakebase.platform.api.security.ScopeRef;
import com.oakebase.platform.api.web.Cursor;
import com.oakebase.platform.api.web.CursorPage;
import com.oakebase.shared.Code;
import com.oakebase.shared.LifecycleStatus;
import org.jspecify.annotations.Nullable;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import static com.oakebase.accounting.internal.error.AccountingError.ACCOUNT_CODE_TAKEN;
import static com.oakebase.accounting.internal.error.AccountingError.ACCOUNT_IN_USE;
import static com.oakebase.accounting.internal.error.AccountingError.ACCOUNT_NOT_FOUND;
import static com.oakebase.accounting.internal.error.AccountingError.ACCOUNT_ORGANIZATION_INACTIVE;
import static com.oakebase.accounting.internal.error.AccountingError.ACCOUNT_PARENT_INVALID;
import static com.oakebase.accounting.internal.error.AccountingError.ACCOUNT_ROLE_TAKEN;

/**
 * The transaction boundary for the chart of accounts. Org-scoped master data, same shape as
 * {@code SupplierService} — read-then-manage authorization, code uniqueness, audit on denial.
 */
@Service
@Transactional(readOnly = true)
public class AccountService {

    private final AuthorizationService authorization;
    private final AuditLog audit;
    private final LedgerAccountRepository accounts;
    private final JournalLineRepository journalLines;
    private final PostingRuleRepository postingRules;
    private final OrganizationQuery organizations;

    private final IdempotencyGuard idempotency;

    AccountService(LedgerAccountRepository accounts, JournalLineRepository journalLines,
                   PostingRuleRepository postingRules, OrganizationQuery organizations, AuthorizationService authorization,
                   AuditLog audit,
                   IdempotencyGuard idempotency) {
        this.idempotency = idempotency;
        this.accounts = accounts;
        this.journalLines = journalLines;
        this.postingRules = postingRules;
        this.organizations = organizations;
        this.authorization = authorization;
        this.audit = audit;
    }

    /**
     * Loads and authorizes in one step — there is no {@code ACCOUNT} scope type, so the only way
     * to learn an account's scope is to read the row. Absent <em>or</em> out-of-scope both throw
     * the same {@code ACCOUNT_NOT_FOUND} (rule 16). Audits the denial — the defect class
     * {@code LocationService}/{@code SupplierService} already found and fixed.
     */
    private LedgerAccount requireReadable(UUID accountId) {
        LedgerAccount account = accounts.findById(accountId)
                .orElseThrow(() -> DomainException.notFound(ACCOUNT_NOT_FOUND, "account", accountId));
        if (!authorization.has(AccountingPermission.READ,
                ScopeRef.organization(account.getOrganizationId()))) {
            audit.record("SECURITY.PERMISSION_DENIED", "SCOPE", accountId,
                    Map.of("permission", AccountingPermission.READ.code(),
                            "scopeType", "ORGANIZATION",
                            "principal", authorization.current().id().toString()));
            throw DomainException.notFound(ACCOUNT_NOT_FOUND, "account", accountId);
        }
        return account;
    }

    private LedgerAccount requireManageable(UUID accountId) {
        LedgerAccount account = requireReadable(accountId);
        authorization.require(AccountingPermission.MANAGE_ACCOUNTS,
                ScopeRef.organization(account.getOrganizationId()));
        return account;
    }

    // ---------------------------------------------------------------- commands

    /**
     * {@link #create} accepting an optional {@code Idempotency-Key} (core plan 19e): with a key, a
     * retry returns the first call's stored response instead of creating a duplicate or answering
     * that the code is taken; without one, exactly {@link #create}.
     */
    @Transactional
    public IdempotentResult<AccountView> create(@Nullable String idempotencyKey, CreateAccountCommand command) {
        return idempotency.executeOptional("accounting.account.create", idempotencyKey, authorization.current().id(),
                command, 201, AccountView.class, () -> create(command));
    }

    @Transactional
    public AccountView create(CreateAccountCommand command) {
        authorization.require(AccountingPermission.MANAGE_ACCOUNTS,
                ScopeRef.organization(command.organizationId()));
        requireActiveOrganization(command.organizationId());
        requireCodeAvailable(command.organizationId(), command.code());
        requireRoleAvailable(command.organizationId(), command.role());
        requireValidParent(command.organizationId(), command.parentId());

        LedgerAccount account = LedgerAccount.create(command.organizationId(), command.code(), command.name(),
                command.accountType(), command.normalBalance(), command.parentId(),
                command.postable(), command.role());
        try {
            return toView(accounts.saveAndFlush(account));
        } catch (DataIntegrityViolationException e) {
            // The proactive checks above are read-then-write with no lock; two concurrent creates
            // can both pass them. account_code_unique/account_role_unique are the database twin —
            // translate the loser's generic constraint violation into the same clean error the
            // proactive check gives the common case, instead of letting it surface as
            // COMMON.VALIDATION_FAILED (GlobalExceptionHandler's catch-all for a constraint the
            // service did not check first).
            throwIfKnownRace(e, command.code(), command.role());
            throw e;
        }
    }

    /**
     * @param expectedVersion the version the caller's {@code If-Match} named, compared inside the
     *                        writing transaction — see {@code AuditableEntity.requireVersion}.
     */
    @Transactional
    public AccountView update(UUID id, long expectedVersion, UpdateAccountCommand command) {
        LedgerAccount account = requireManageable(id);
        account.requireVersion(expectedVersion);
        // Locked before the questions below: a posting rule being saved for this account holds it FOR SHARE until it commits,
        // so we wait for it and then see it, instead of both passing their checks and meeting afterwards.
        accounts.findByIdForUpdate(id);

        if (!Objects.equals(command.role(), account.getRole())) {
            requireRoleAvailable(account.getOrganizationId(), command.role());
            requireNoPostingsBeforeControlRole(account, command.role());
            if (command.role() != null && command.role().isControl()) {
                requireNoActiveRule(account, "given a control role");
            }
        }
        if (!Objects.equals(command.parentId(), account.getParentId())) {
            requireValidParent(account.getOrganizationId(), command.parentId());
            requireNoCycle(id, command.parentId());
        }

        if (!command.postable() && account.isPostable()) {
            requireNoActiveRule(account, "made a heading");
        }
        account.update(command.name(), command.parentId(), command.postable(), command.role());
        accounts.flush();
        return toView(account);
    }

    @Transactional
    public AccountView archive(UUID id) {
        LedgerAccount account = requireManageable(id);
        accounts.findByIdForUpdate(id);    // see update(): wait for a rule being saved for this account, then see it
        if (journalLines.existsByAccountId(id)) {
            throw DomainException.conflict(ACCOUNT_IN_USE,
                    "account " + account.getCode() + " has journal lines posted against it and "
                            + "cannot be archived",
                    Map.of("accountId", id.toString()));
        }
        requireNoActiveRule(account, "archived");
        account.archive();
        accounts.flush();
        return toView(account);
    }

    @Transactional
    public AccountView activate(UUID id) {
        LedgerAccount account = requireManageable(id);
        requireActiveOrganization(account.getOrganizationId());
        account.activate();
        accounts.flush();
        return toView(account);
    }

    // ---------------------------------------------------------------- queries

    public AccountView getById(UUID id) {
        return toView(requireReadable(id));
    }

    /**
     * All-or-nothing by organization scope, same as {@code SupplierService.listFor}.
     *
     * @param status {@code null} lists every account; otherwise only that status.
     */
    @Transactional(readOnly = true)
    public CursorPage<AccountView> listFor(UUID organizationId, LifecycleStatus status, String cursor, int limit) {
        if (!authorization.has(AccountingPermission.READ, ScopeRef.organization(organizationId))) {
            return CursorPage.empty();
        }
        int size = Cursor.limit(limit);
        List<String> after = Cursor.decode(cursor, "accounts", 2);
        List<LedgerAccount> fetched = accounts.page(organizationId, status,
                after == null ? null : Cursor.key(after.get(0), Code::of),
                after == null ? null : Cursor.uuid(after.get(1)), Limit.of(size + 1));
        return CursorPage.of(fetched, size, AccountService::toView,
                last -> Cursor.encode("accounts", last.getCode(), last.getId()));
    }

    // ---------------------------------------------------------------- helpers

    private void requireActiveOrganization(UUID organizationId) {
        if (!organizations.existsAndActive(organizationId)) {
            throw DomainException.conflict(ACCOUNT_ORGANIZATION_INACTIVE,
                    "organization " + organizationId + " does not exist or is archived",
                    Map.of("organizationId", organizationId.toString()));
        }
    }

    private void requireCodeAvailable(UUID organizationId, Code code) {
        if (accounts.existsByOrganizationIdAndCode(organizationId, code)) {
            throw DomainException.conflict(ACCOUNT_CODE_TAKEN,
                    "account code " + code + " is already used in this organization",
                    Map.of("code", code.value()));
        }
    }

    /** Called on create, and on update only when the role is actually changing — so "taken" here
     *  always means taken by a different account. */
    private void requireRoleAvailable(UUID organizationId, AccountRole role) {
        if (role == null) {
            return;
        }
        if (accounts.existsByOrganizationIdAndRole(organizationId, role)) {
            throw DomainException.conflict(ACCOUNT_ROLE_TAKEN,
                    "role " + role + " is already mapped to another account in this organization",
                    Map.of("role", role.name()));
        }
    }

    /** An account an active posting rule sends postings to cannot stop being a destination: repoint or archive the rule first. */
    private void requireNoActiveRule(LedgerAccount account, String what) {
        if (postingRules.existsByAccountIdAndStatus(account.getId(), LifecycleStatus.ACTIVE)) {
            throw DomainException.conflict(ACCOUNT_IN_USE,
                    "account " + account.getCode() + " is the destination of an active posting rule and cannot be " + what
                            + "; repoint or archive the rule first",
                    Map.of("accountId", account.getId().toString()));
        }
    }

    /**
     * A control account's balance is the sum of a sub-ledger, so an account that already carries lines - posted by hand,
     * since a flow never posts to an account before its role is mapped - cannot become one (core plan 43, X0): the
     * restriction would stand on a history that no sub-ledger explains, and it can never be loosened again. Map the role
     * to a fresh account and move on; an account that was a control account may still take an ordinary role.
     */
    private void requireNoPostingsBeforeControlRole(LedgerAccount account, AccountRole role) {
        if (role != null && role.isControl() && journalLines.existsByAccountId(account.getId())) {
            throw DomainException.conflict(ACCOUNT_IN_USE,
                    "account " + account.getCode() + " has journal lines posted against it and cannot take the control role "
                            + role + "; map the role to an account with no postings",
                    Map.of("accountId", account.getId().toString(), "role", role.name()));
        }
    }

    private void requireValidParent(UUID organizationId, UUID parentId) {
        if (parentId == null) {
            return;
        }
        boolean sameOrg = accounts.findOrganizationIdById(parentId)
                .map(organizationId::equals)
                .orElse(false);
        if (!sameOrg) {
            throw DomainException.conflict(ACCOUNT_PARENT_INVALID,
                    "parent account " + parentId + " does not exist or is in another organization",
                    Map.of("parentId", parentId.toString()));
        }
    }

    /** On re-parent: the new parent may not be this account or one of its descendants. */
    private void requireNoCycle(UUID accountId, UUID parentId) {
        UUID walker = parentId;
        int guard = 0;
        while (walker != null) {
            if (walker.equals(accountId)) {
                throw DomainException.conflict(ACCOUNT_PARENT_INVALID,
                        "that parent would make account " + accountId + " an ancestor of itself",
                        Map.of("accountId", accountId.toString()));
            }
            if (++guard > 100) {
                // pre-existing cycle in the data — defend rather than loop forever
                throw DomainException.conflict(ACCOUNT_PARENT_INVALID,
                        "the account hierarchy above " + parentId + " is too deep or cyclic",
                        Map.of("parentId", parentId.toString()));
            }
            walker = accounts.findParentIdById(walker).orElse(null);
        }
    }

    /** Throws the clean domain error a recognized unique-constraint race maps to; returns
     *  normally (letting the caller rethrow the original) for anything it does not recognize. */
    private static void throwIfKnownRace(DataIntegrityViolationException e, Code code, AccountRole role) {
        String message = e.getMostSpecificCause().getMessage();
        if (message == null) {
            return;
        }
        if (message.contains("account_code_unique")) {
            throw DomainException.conflict(ACCOUNT_CODE_TAKEN,
                    "account code " + code + " is already used in this organization",
                    Map.of("code", code.value()));
        }
        if (role != null && message.contains("account_role_unique")) {
            throw DomainException.conflict(ACCOUNT_ROLE_TAKEN,
                    "role " + role + " is already mapped to another account in this organization",
                    Map.of("role", role.name()));
        }
    }

    private static AccountView toView(LedgerAccount account) {
        return new AccountView(
                account.getId(),
                account.getOrganizationId(),
                account.getCode(),
                account.getName(),
                account.getAccountType(),
                account.getNormalBalance(),
                account.getParentId(),
                account.isPostable(),
                account.getRole(),
                account.getPostingRestriction(),
                account.getStatus(),
                account.getVersion());
    }
}
