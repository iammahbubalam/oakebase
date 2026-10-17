package com.oakebase.platform.internal.jpa;

import com.oakebase.platform.api.security.CurrentUser;
import com.oakebase.platform.api.security.PrincipalType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("who is doing this (core plan 33)")
class ActorAuditorAwareTest {

    private final ActorAuditorAware auditor = new ActorAuditorAware();

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    @Test
    @DisplayName("a signed-in principal is the author")
    void signedIn() {
        UUID id = UUID.randomUUID();
        CurrentUser user = new CurrentUser(id, PrincipalType.STAFF, "Rahim", false, Set.of());
        SecurityContextHolder.getContext()
                .setAuthentication(UsernamePasswordAuthenticationToken.authenticated(user, null, Set.of()));

        assertThat(auditor.getCurrentAuditor()).contains(id);
    }

    @Test
    @DisplayName("nobody signed in is no author, never a made-up one")
    void nobody() {
        assertThat(auditor.getCurrentAuditor()).isEmpty();
    }

    @Test
    @DisplayName("an anonymous caller is no author")
    void anonymous() {
        SecurityContextHolder.getContext().setAuthentication(new AnonymousAuthenticationToken(
                "key", "anonymous", AuthorityUtils.createAuthorityList("ROLE_ANONYMOUS")));

        assertThat(auditor.getCurrentAuditor()).isEmpty();
    }
}
