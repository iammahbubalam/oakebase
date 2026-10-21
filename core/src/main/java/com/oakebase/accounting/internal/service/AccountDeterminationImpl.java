package com.oakebase.accounting.internal.service;

import com.oakebase.accounting.api.query.AccountDetermination;
import com.oakebase.accounting.api.type.AccountRole;
import com.oakebase.accounting.api.type.PostingContext;
import com.oakebase.accounting.api.view.Determination;
import com.oakebase.accounting.internal.domain.LedgerAccount;
import com.oakebase.accounting.internal.domain.PostingRule;
import com.oakebase.accounting.internal.persistence.LedgerAccountRepository;
import com.oakebase.accounting.internal.persistence.PostingRuleRepository;
import com.oakebase.organization.api.query.LocationQuery;
import com.oakebase.platform.api.error.DomainException;
import com.oakebase.shared.LifecycleStatus;
import com.oakebase.shared.rule.DecisionTable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static com.oakebase.accounting.internal.error.AccountingError.ACCOUNT_ROLE_NOT_MAPPED;
import static com.oakebase.accounting.internal.error.AccountingError.POSTING_RULE_ACCOUNT_UNUSABLE;

/**
 * Which account does an automated posting use (core plan 43, X1)? The organization's active rules for the role form a
 * {@link DecisionTable}; the most specific one that fits the situation wins; with none, the account mapped to the role.
 *
 * <p>The rules and the account are read inside the caller's transaction and never written. Nothing is cached: a rule saved
 * a moment ago applies to the next posting. (Under READ COMMITTED an account archived between this answer and the posting
 * is caught by the posting itself, which refuses an inactive account.)
 */
@Service
@Transactional(readOnly = true)
class AccountDeterminationImpl implements AccountDetermination {

    private final PostingRuleRepository rules;
    private final LedgerAccountRepository accounts;
    private final LocationQuery locations;
    private final MappedAccounts mapped;

    AccountDeterminationImpl(PostingRuleRepository rules, LedgerAccountRepository accounts, LocationQuery locations,
                             MappedAccounts mapped) {
        this.rules = rules;
        this.accounts = accounts;
        this.locations = locations;
        this.mapped = mapped;
    }

    @Override
    public Optional<Determination> find(UUID organizationId, AccountRole role, PostingContext context) {
        PostingContext situation = context == null ? PostingContext.none() : context;
        return findAll(organizationId, role, List.of(situation)).get(situation);
    }

    @Override
    public Map<PostingContext, Optional<Determination>> findAll(UUID organizationId, AccountRole role,
                                                                Collection<PostingContext> situations) {
        // A control role takes no rules (the V21 CHECK makes one impossible), so asking would only cost a query.
        List<PostingRule> active = role.isControl() ? List.of()
                : rules.findByOrganizationIdAndRoleAndStatus(organizationId, role, LifecycleStatus.ACTIVE);
        // The unique index keeps two active rules from setting the same conditions, and the CHECKs keep the codes normalised,
        // so building the table cannot clash.
        DecisionTable<PostingRule> table = active.isEmpty() ? null : DecisionTable.of(PostingContext.PRECEDENCE,
                active.stream().map(rule -> new DecisionTable.Row<>(rule.getId().toString(), rule.conditions().asConditions(), rule))
                        .toList());
        Optional<Determination> defaultAccount = null;

        Map<PostingContext, Optional<Determination>> found = new LinkedHashMap<>();
        for (PostingContext requested : situations) {
            PostingContext situation = requested == null ? PostingContext.none() : requested;
            if (found.containsKey(situation)) {
                continue;
            }
            Optional<Determination> chosen = table == null ? Optional.empty()
                    : byRule(organizationId, role, withDerivedOrgUnit(organizationId, situation, active), table);
            if (chosen.isEmpty()) {
                if (defaultAccount == null) {
                    // The default is the account mapped to the role: one definition, in MappedAccounts; read once per call.
                    defaultAccount = mapped.accountFor(organizationId, role).map(accountId -> new Determination(accountId, null,
                            "no posting rule fits: the account mapped to " + role));
                }
                chosen = defaultAccount;
            }
            found.put(situation, chosen);
        }
        return found;
    }

    @Override
    public Determination resolve(UUID organizationId, AccountRole role, PostingContext context) {
        return find(organizationId, role, context).orElseThrow(() -> new DomainException(ACCOUNT_ROLE_NOT_MAPPED,
                "organization " + organizationId + " has no active, postable account mapped to role " + role,
                Map.of("role", role.name())));
    }

    private Optional<Determination> byRule(UUID organizationId, AccountRole role, PostingContext situation,
                                           DecisionTable<PostingRule> table) {
        return table.resolve(situation.asConditions()).map(match -> {
            PostingRule rule = match.row().outcome();
            // Repeated reads of one account inside this transaction are served by the persistence context, not the database.
            LedgerAccount account = accounts.findById(rule.getAccountId()).orElseThrow(() -> unusable(rule, "it no longer exists"));
            String problem = PostingRule.unsuitability(organizationId, role, account);
            if (problem != null) {
                throw unusable(rule, problem);
            }
            return new Determination(account.getId(), rule.getId(),
                    match.explanation() + " -> account " + account.getCode());
        });
    }

    /**
     * A caller that names a location but not the org unit that answered for it gets the location's own org unit, so a
     * rule on an org unit applies to the places it operates. Only looked up when some rule actually asks.
     */
    private PostingContext withDerivedOrgUnit(UUID organizationId, PostingContext context, List<PostingRule> active) {
        boolean someRuleAsks = active.stream().anyMatch(rule -> rule.conditions().orgUnitId() != null);
        if (!someRuleAsks || context.orgUnitId() != null || context.locationId() == null) {
            return context;
        }
        return locations.findById(context.locationId())
                .filter(location -> organizationId.equals(location.organizationId()))
                .map(location -> context.withOrgUnit(location.effectiveOrgUnitId()))
                .orElse(context);
    }

    private static DomainException unusable(PostingRule rule, String problem) {
        return new DomainException(POSTING_RULE_ACCOUNT_UNUSABLE,
                "posting rule " + rule.getId() + " applies but its account cannot be used: " + problem,
                Map.of("ruleId", rule.getId().toString()));
    }
}
