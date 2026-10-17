package com.oakebase.platform.internal.jpa;

import com.oakebase.platform.api.security.CurrentUser;
import org.springframework.data.domain.AuditorAware;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.UUID;

/**
 * Who is doing this (core plan 33): the signed-in principal's id, which Spring Data's auditing writes into
 * {@code created_by} when a row is created and {@code updated_by} whenever it changes.
 *
 * <p>Empty - so the column stays {@code null}, never a made-up id - when nobody is signed in: a scheduled job, an event
 * listener that runs after the request has finished, a test that sets no caller. A row written by the system says
 * so by having no author. Ledger rows ({@code journal_entry}, {@code stock_movement}) take their author explicitly from
 * the posting service and are not touched by this.
 */
@Component
class ActorAuditorAware implements AuditorAware<UUID> {

    @Override
    public Optional<UUID> getCurrentAuditor() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated()) {
            return Optional.empty();
        }
        return authentication.getPrincipal() instanceof CurrentUser user ? Optional.of(user.id()) : Optional.empty();
    }
}
