package com.oakebase.platform.api.security;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("ScopeRef")
class ScopeRefTest {

    private static final UUID ID = UUID.randomUUID();

    @Test
    @DisplayName("factories set the matching type")
    void factories() {
        assertThat(ScopeRef.organization(ID).type()).isEqualTo(ScopeType.ORGANIZATION);
        assertThat(ScopeRef.orgUnit(ID).type()).isEqualTo(ScopeType.ORG_UNIT);
        assertThat(ScopeRef.location(ID).type()).isEqualTo(ScopeType.LOCATION);
    }

    @Test
    @DisplayName("type is part of identity - the same id at two levels is two different scopes")
    void typeIsPartOfIdentity() {
        // If this ever became false, an org unit grant would satisfy a location check on the same id.
        assertThat(ScopeRef.orgUnit(ID)).isNotEqualTo(ScopeRef.location(ID));
        assertThat(ScopeRef.location(ID)).isNotEqualTo(ScopeRef.organization(ID));
        assertThat(ScopeRef.location(ID)).isEqualTo(ScopeRef.location(ID));
    }

    @Test
    @DisplayName("equal scopes hash equally, so set membership works")
    void hashesForSetMembership() {
        // holds() is a set lookup. If this broke, authorization would deny valid grants.
        assertThat(ScopeRef.location(ID)).hasSameHashCodeAs(ScopeRef.location(ID));
        assertThat(java.util.Set.of(ScopeRef.location(ID))).contains(ScopeRef.location(ID));
    }

    @Test
    @DisplayName("rejects null parts rather than creating a scope that matches nothing")
    void rejectsNulls() {
        assertThatThrownBy(() -> new ScopeRef(null, ID)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new ScopeRef(ScopeType.LOCATION, null))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("isOfType answers without exposing the enum to callers")
    void isOfType() {
        assertThat(ScopeRef.location(ID).isOfType(ScopeType.LOCATION)).isTrue();
        assertThat(ScopeRef.location(ID).isOfType(ScopeType.ORG_UNIT)).isFalse();
    }

    @Test
    @DisplayName("renders for logs")
    void rendering() {
        assertThat(ScopeRef.location(ID)).hasToString("LOCATION:" + ID);
        assertThat(ScopeRef.orgUnit(ID)).hasToString("ORG_UNIT:" + ID);
    }
}
