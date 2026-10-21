package com.oakebase.accounting.internal.service;

import com.oakebase.accounting.api.query.AccountDetermination;
import com.oakebase.accounting.api.type.AccountRole;
import com.oakebase.accounting.api.type.PostingContext;
import com.oakebase.accounting.api.view.Determination;
import com.oakebase.accounting.api.view.PostingResolutionView;
import com.oakebase.accounting.api.view.PostingRuleView;
import com.oakebase.accounting.internal.domain.LedgerAccount;
import com.oakebase.accounting.internal.domain.PostingRule;
import com.oakebase.accounting.internal.permission.AccountingPermission;
import com.oakebase.accounting.internal.persistence.LedgerAccountRepository;
import com.oakebase.accounting.internal.persistence.PostingRuleRepository;
import com.oakebase.accounting.internal.service.command.CreatePostingRuleCommand;
import com.oakebase.organization.api.query.LocationQuery;
import com.oakebase.organization.api.query.OrgUnitQuery;
import com.oakebase.organization.api.query.OrganizationQuery;
import com.oakebase.platform.api.audit.AuditLog;
import com.oakebase.platform.api.error.DomainException;
import com.oakebase.platform.api.idempotency.IdempotencyGuard;
import com.oakebase.platform.api.idempotency.IdempotentResult;
import com.oakebase.platform.api.security.AuthorizationService;
import com.oakebase.platform.api.security.ScopeRef;
import com.oakebase.platform.api.web.Cursor;
import com.oakebase.platform.api.web.CursorPage;
import com.oakebase.shared.LifecycleStatus;
import com.oakebase.shared.rule.DecisionTable;
import org.jspecify.annotations.Nullable;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.oakebase.accounting.internal.error.AccountingError.ACCOUNT_ORGANIZATION_INACTIVE;
import static com.oakebase.accounting.internal.error.AccountingError.LOCATION_NOT_FOUND;
import static com.oakebase.accounting.internal.error.AccountingError.ORG_UNIT_NOT_FOUND;
import static com.oakebase.accounting.internal.error.AccountingError.POSTING_RULE_ACCOUNT_UNSUITABLE;
import static com.oakebase.accounting.internal.error.AccountingError.POSTING_RULE_DUPLICATE;
import static com.oakebase.accounting.internal.error.AccountingError.POSTING_RULE_NOT_FOUND;

/**
 * The transaction boundary for posting rules (core plan 43, X1): which account an automated posting uses when the
 * situation is not the default one. Org-scoped master data, same shape as {@code AccountService} - read to see
 * (otherwise 404, rule 16), manage to change, an audit entry for every change because a rule decides where money lands.
 *
 * <p>Managing rules takes {@code ACCOUNTING.MANAGE_ACCOUNTS}, the chart's administrators.
 */
@Service
@Transactional(readOnly = true)
public class PostingRuleService {

    private final AuthorizationService authorization;
    private final AuditLog audit;
    private final PostingRuleRepository rules;
    private final LedgerAccountRepository accounts;
    private final OrganizationQuery organizations;
    private final LocationQuery locations;
    private final OrgUnitQuery orgUnits;
    private final IdempotencyGuard idempotency;
    private final AccountDetermination determination;

    PostingRuleService(AuthorizationService authorization, AuditLog audit, PostingRuleRepository rules,
                       LedgerAccountRepository accounts, OrganizationQuery organizations, LocationQuery locations,
                       OrgUnitQuery orgUnits, IdempotencyGuard idempotency, AccountDetermination determination) {
        this.authorization = authorization;
        this.audit = audit;
        this.rules = rules;
        this.accounts = accounts;
        this.organizations = organizations;
        this.locations = locations;
        this.orgUnits = orgUnits;
        this.idempotency = idempotency;
        this.determination = determination;
    }

    // ---------------------------------------------------------------- commands

    /** {@link #create} accepting an optional {@code Idempotency-Key}: a retry returns the first call's stored response. */
    @Transactional
    public IdempotentResult<PostingRuleView> create(@Nullable String idempotencyKey, CreatePostingRuleCommand command) {
        return idempotency.executeOptional("accounting.postingRule.create", idempotencyKey, authorization.current().id(),
                command, 201, PostingRuleView.class, () -> create(command));
    }

    @Transactional
    public PostingRuleView create(CreatePostingRuleCommand command) {
        UUID organizationId = command.organizationId();
        authorization.require(AccountingPermission.MANAGE_ACCOUNTS, ScopeRef.organization(organizationId));
        if (!organizations.existsAndActive(organizationId)) {
            throw DomainException.conflict(ACCOUNT_ORGANIZATION_INACTIVE,
                    "organization " + organizationId + " does not exist or is archived",
                    Map.of("organizationId", organizationId.toString()));
        }
        PostingContext conditions = command.conditions();
        requireLocation(organizationId, conditions.locationId());
        requireOrgUnit(organizationId, conditions.orgUnitId());

        PostingRule rule = PostingRule.create(organizationId, command.role(), conditions,
                requireAccount(organizationId, command.role(), command.accountId()));
        requireNoDuplicate(rule, null);
        try {
            rules.saveAndFlush(rule);
        } catch (DataIntegrityViolationException e) {
            throw translateRace(e, rule);
        }
        audit.record("ACCOUNTING.POSTING_RULE_CREATED", "POSTING_RULE", rule.getId(), detail(rule, null));
        return toView(rule);
    }

    /** Points the rule at another account; role and conditions never change - a different situation is a different rule. */
    @Transactional
    public PostingRuleView changeAccount(UUID id, long expectedVersion, UUID accountId) {
        PostingRule rule = requireManageable(id);
        rule.requireVersion(expectedVersion);
        UUID before = rule.getAccountId();
        LedgerAccount account = requireAccount(rule.getOrganizationId(), rule.getRole(), accountId);
        if (accountId.equals(before) && rule.isActive()) {
            return toView(rule);    // already pointing there: no new version, nothing to audit
        }
        rule.changeAccount(account);
        rules.flush();
        audit.record("ACCOUNTING.POSTING_RULE_CHANGED", "POSTING_RULE", rule.getId(), detail(rule, before));
        return toView(rule);
    }

    @Transactional
    public PostingRuleView archive(UUID id) {
        PostingRule rule = requireManageable(id);
        rule.archive();
        rules.flush();
        audit.record("ACCOUNTING.POSTING_RULE_ARCHIVED", "POSTING_RULE", rule.getId(), detail(rule, null));
        return toView(rule);
    }

    /** Brings an archived rule back - re-checked against today's chart and today's other rules. */
    @Transactional
    public PostingRuleView activate(UUID id) {
        PostingRule rule = requireManageable(id);
        rule.requireNotActive();
        // Checked while the rule is still archived: the lookup below must not see it, and nothing is flushed that the
        // unique index could refuse before the clean error is given.
        PostingRule.requireSuitable(rule.getOrganizationId(), rule.getRole(),
                requireAccount(rule.getOrganizationId(), rule.getRole(), rule.getAccountId()));
        requireNoDuplicate(rule, rule.getId());
        rule.activate();
        try {
            rules.flush();
        } catch (DataIntegrityViolationException e) {
            throw translateRace(e, rule);
        }
        audit.record("ACCOUNTING.POSTING_RULE_ACTIVATED", "POSTING_RULE", rule.getId(), detail(rule, null));
        return toView(rule);
    }

    // ---------------------------------------------------------------- queries

    public PostingRuleView getById(UUID id) {
        return toView(requireReadable(id));
    }

    /** All-or-nothing by organization scope, like {@code AccountService.listFor}: nothing readable reads as an empty page. */
    @Transactional(readOnly = true)
    public CursorPage<PostingRuleView> listFor(UUID organizationId, @Nullable AccountRole role,
                                               @Nullable LifecycleStatus status, @Nullable String cursor, int limit) {
        if (!authorization.has(AccountingPermission.READ, ScopeRef.organization(organizationId))) {
            return CursorPage.empty();
        }
        int size = Cursor.limit(limit);
        List<String> after = Cursor.decode(cursor, "posting-rules", 1);
        List<PostingRule> fetched = rules.page(organizationId, role, status, after == null ? null : Cursor.uuid(after.get(0)),
                Limit.of(size + 1));
        return CursorPage.of(fetched, size, PostingRuleService::toView, last -> Cursor.encode("posting-rules", last.getId()));
    }

    /** "Where would this post, and why?" - the screen's answer, and the accountant's way to check a rule before relying on it. */
    public PostingResolutionView resolve(UUID organizationId, AccountRole role, PostingContext context) {
        authorization.require(AccountingPermission.READ, ScopeRef.organization(organizationId));
        Determination found = determination.resolve(organizationId, role, context);
        LedgerAccount account = accounts.findById(found.accountId()).orElseThrow();
        return new PostingResolutionView(account.getId(), account.getCode().value(), account.getName(), found.ruleId(),
                found.explanation());
    }

    // ---------------------------------------------------------------- helpers

    private PostingRule requireReadable(UUID id) {
        UUID organizationId = rules.findOrganizationIdById(id)
                .orElseThrow(() -> DomainException.notFound(POSTING_RULE_NOT_FOUND, "posting rule", id));
        if (!authorization.has(AccountingPermission.READ, ScopeRef.organization(organizationId))) {
            audit.record("SECURITY.PERMISSION_DENIED", "SCOPE", id, Map.of(
                    "permission", AccountingPermission.READ.code(),
                    "scopeType", "ORGANIZATION",
                    "principal", authorization.current().id().toString()));
            throw DomainException.notFound(POSTING_RULE_NOT_FOUND, "posting rule", id);
        }
        return rules.findById(id).orElseThrow(() -> DomainException.notFound(POSTING_RULE_NOT_FOUND, "posting rule", id));
    }

    private PostingRule requireManageable(UUID id) {
        PostingRule rule = requireReadable(id);
        authorization.require(AccountingPermission.MANAGE_ACCOUNTS, ScopeRef.organization(rule.getOrganizationId()));
        return rule;
    }

    /** A missing account and another organization's account are reported the same way (rule 16). */
    private LedgerAccount requireAccount(UUID organizationId, AccountRole role, UUID accountId) {
        // FOR SHARE until commit: the account cannot be archived, made a heading or given a control role while this rule is
        // being saved. A missing account and another organization's are still answered alike.
        return accounts.findByIdForShare(accountId)
                .filter(account -> organizationId.equals(account.getOrganizationId()))
                .orElseThrow(() -> new DomainException(POSTING_RULE_ACCOUNT_UNSUITABLE,
                        "account " + accountId + " does not exist in this organization (needed for a " + role + " rule)"));
    }

    private void requireLocation(UUID organizationId, @Nullable UUID locationId) {
        if (locationId == null) {
            return;
        }
        locations.findById(locationId)
                .filter(found -> organizationId.equals(found.organizationId()))
                .filter(found -> found.status().isActive() && !found.isSystem())
                .orElseThrow(() -> new DomainException(LOCATION_NOT_FOUND,
                        "location " + locationId + " does not exist in organization " + organizationId
                                + ", is archived, or is the system transit location"));
    }

    private void requireOrgUnit(UUID organizationId, @Nullable UUID orgUnitId) {
        if (orgUnitId == null) {
            return;
        }
        orgUnits.findById(orgUnitId)
                .filter(found -> organizationId.equals(found.organizationId()))
                .filter(found -> found.status().isActive())
                .orElseThrow(() -> new DomainException(ORG_UNIT_NOT_FOUND,
                        "org unit " + orgUnitId + " does not exist in organization " + organizationId + " or is archived"));
    }

    /**
     * No other active rule for the role may set exactly these conditions. Asked of the decision table's own duplicate
     * check, so "the same" means the same thing here as it does when the rules are applied.
     */
    private void requireNoDuplicate(PostingRule candidate, @Nullable UUID candidateIdToSkip) {
        List<DecisionTable.Row<PostingRule>> rows = new ArrayList<>();
        for (PostingRule other : rules.findByOrganizationIdAndRoleAndStatus(candidate.getOrganizationId(), candidate.getRole(),
                LifecycleStatus.ACTIVE)) {
            if (candidateIdToSkip == null || !candidateIdToSkip.equals(other.getId())) {
                rows.add(new DecisionTable.Row<>(other.getId().toString(), other.conditions().asConditions(), other));
            }
        }
        rows.add(new DecisionTable.Row<>("new", candidate.conditions().asConditions(), candidate));
        DecisionTable.findDuplicate(rows).ifPresent(clash -> {
            String other = "new".equals(clash.firstRowId()) ? clash.secondRowId() : clash.firstRowId();
            throw duplicate(candidate.getRole(), "rule " + other + " already does");
        });
    }

    /**
     * The duplicate check is read-then-write with no lock, so two concurrent saves can both pass it; the unique index is
     * the database twin. The loser gets the same clean error as the common case, not a generic constraint violation.
     */
    private static RuntimeException translateRace(DataIntegrityViolationException e, PostingRule rule) {
        String message = e.getMostSpecificCause().getMessage();
        if (message != null && message.contains("posting_rule_active_unique")) {
            return duplicate(rule.getRole(), "another rule saved a moment ago");
        }
        return e;
    }

    private static DomainException duplicate(AccountRole role, String why) {
        return new DomainException(POSTING_RULE_DUPLICATE,
                "an active " + role + " rule with exactly these conditions exists: " + why);
    }

    private static Map<String, Object> detail(PostingRule rule, @Nullable UUID accountBefore) {
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("organizationId", rule.getOrganizationId().toString());
        detail.put("role", rule.getRole().name());
        detail.put("accountId", rule.getAccountId().toString());
        if (accountBefore != null) {
            detail.put("accountIdBefore", accountBefore.toString());
        }
        detail.put("conditions", rule.conditions().asConditions().entrySet().stream()
                .collect(LinkedHashMap::new, (map, entry) -> map.put(entry.getKey(), entry.getValue().toString()), Map::putAll));
        detail.put("status", rule.getStatus().name());
        return detail;
    }

    private static PostingRuleView toView(PostingRule rule) {
        PostingContext conditions = rule.conditions();
        return new PostingRuleView(rule.getId(), rule.getOrganizationId(), rule.getRole(), conditions.locationId(),
                conditions.orgUnitId(), conditions.productCategoryId(), conditions.paymentMethod(), conditions.reasonCode(),
                rule.getAccountId(), rule.getStatus(), rule.getVersion());
    }
}
