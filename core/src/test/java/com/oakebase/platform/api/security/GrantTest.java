package com.oakebase.platform.api.security;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("Grant")
class GrantTest {

    private static final ScopeRef SCOPE = ScopeRef.warehouse(UUID.randomUUID());

    private enum P implements Permission {
        ADJUST("INVENTORY.ADJUST"), READ("INVENTORY.READ");

        private final String code;
        P(String code) { this.code = code; }
        @Override public String code()        { return code; }
        @Override public String description() { return "test"; }
    }

    /** A second enum declaring a code that already exists — what the uniqueness test prevents. */
    private enum Impostor implements Permission {
        ADJUST("INVENTORY.ADJUST");

        private final String code;
        Impostor(String code) { this.code = code; }
        @Override public String code()        { return code; }
        @Override public String description() { return "test"; }
    }

    @Test
    @DisplayName("matches the permission it was created from")
    void matches() {
        assertThat(Grant.of(P.ADJUST, SCOPE).isFor(P.ADJUST)).isTrue();
        assertThat(Grant.of(P.ADJUST, SCOPE).isFor(P.READ)).isFalse();
    }

    @Test
    @DisplayName("matches by code, not by enum identity — which is why codes must be unique")
    void matchesByCode() {
        // A grant loaded from the database is a string; identity cannot import the enum that
        // declared it. So a duplicate code in another module WOULD match here — and that is
        // exactly what ErrorCatalogTest's uniqueness rule exists to make impossible.
        assertThat(Grant.of(P.ADJUST, SCOPE).isFor(Impostor.ADJUST)).isTrue();
    }

    @Test
    @DisplayName("carries the code, not the enum, so a stored grant needs no import to rebuild")
    void carriesCode() {
        assertThat(Grant.of(P.ADJUST, SCOPE).permissionCode()).isEqualTo("INVENTORY.ADJUST");
        assertThat(new Grant("INVENTORY.ADJUST", SCOPE)).isEqualTo(Grant.of(P.ADJUST, SCOPE));
    }

    @Test
    @DisplayName("rejects null parts")
    void rejectsNulls() {
        assertThatThrownBy(() -> new Grant(null, SCOPE)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new Grant("X.Y", null)).isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("renders for audit entries")
    void rendering() {
        assertThat(Grant.of(P.ADJUST, SCOPE)).hasToString("INVENTORY.ADJUST @ " + SCOPE);
    }
}
