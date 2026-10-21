package com.oakebase.accounting.internal.service;

import com.oakebase.accounting.api.type.AccountRole;
import com.oakebase.accounting.internal.persistence.LedgerAccountRepository;
import com.oakebase.shared.LifecycleStatus;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;
import java.util.UUID;

/**
 * "The account mapped to this role": the single definition of the default that account determination falls back on (core
 * plan 43, X1). Module-private on purpose - it was once published as {@code LedgerQuery.accountFor}, and every posting site
 * used it; now {@code AccountDetermination} is the only door, so a posting cannot find an account without the
 * organization's posting rules being asked first.
 */
@Component
@Transactional(readOnly = true)
class MappedAccounts {

    private final LedgerAccountRepository accounts;

    MappedAccounts(LedgerAccountRepository accounts) {
        this.accounts = accounts;
    }

    /**
     * The organization's active, postable account carrying the role, or empty. Archiving an account never clears its role
     * ({@code account_role_unique} would then block remapping it to a replacement while the archived one still holds it),
     * so without this filter a caller resolving "the AR control account" could get back an archived or non-postable
     * account, then have {@code JournalEntry.post} reject the whole document at the very last step with
     * {@code ACCOUNT_NOT_POSTABLE}. Fail at resolution time, instead.
     */
    Optional<UUID> accountFor(UUID organizationId, AccountRole role) {
        return accounts.findByOrganizationIdAndRole(organizationId, role)
                .filter(account -> account.getStatus() == LifecycleStatus.ACTIVE && account.isPostable())
                .map(account -> account.getId());
    }
}
