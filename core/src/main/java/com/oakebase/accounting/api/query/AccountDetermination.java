package com.oakebase.accounting.api.query;

import com.oakebase.accounting.api.type.AccountRole;
import com.oakebase.accounting.api.type.PostingContext;
import com.oakebase.accounting.api.view.Determination;

import java.util.Collection;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Which account does an automated posting use? (core plan 43, X1.) The one way posting code finds an account: a role and
 * the situation in, an account and the reason out.
 *
 * <p>The most specific active posting rule for the role that fits the situation wins; when none does, the account mapped
 * to the role is used, so an organization with no rules sees no change. This is the only way to find the account for a role:
 * it was once also published as {@code LedgerQuery.accountFor}, removed so that no posting can skip the rules. Always scoped to
 * the organization named: another organization's rules and accounts are never considered.
 *
 * <p>No authorization check here, as with {@code PostingService}: the HTTP entry point or the owning document has
 * already authorized the action.
 */
public interface AccountDetermination {

    /**
     * @return the determination, or empty when no rule fits and no active, postable account is mapped to the role
     * @throws com.oakebase.platform.api.error.DomainException {@code ACCOUNTING.POSTING_RULE_ACCOUNT_UNUSABLE}
     *         when the winning rule's account has since been archived, made a heading or made system-only - a
     *         rule is never skipped silently, since that would post somewhere the owner did not choose
     */
    Optional<Determination> find(UUID organizationId, AccountRole role, PostingContext context);

    /**
     * As {@link #find} for several situations at once - what a document does when its lines fall in different product
     * categories. The organization's rules for the role are read once for the whole call, not once per situation, and a
     * control role (which takes no rules) reads none. A {@code null} situation reads as "no situation".
     *
     * @return one entry per distinct situation, in the order first given; empty where nothing is mapped to the role
     */
    Map<PostingContext, Optional<Determination>> findAll(UUID organizationId, AccountRole role,
                                                         Collection<PostingContext> situations);

    /**
     * As {@link #find}, but a posting site cannot continue without an account.
     *
     * @throws com.oakebase.platform.api.error.DomainException {@code ACCOUNTING.ACCOUNT_ROLE_NOT_MAPPED}
     *         naming the role
     */
    Determination resolve(UUID organizationId, AccountRole role, PostingContext context);
}
