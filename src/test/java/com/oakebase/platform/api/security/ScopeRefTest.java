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
        assertThat(ScopeRef.branch(ID).type()).isEqualTo(ScopeType.BRANCH);
        assertThat(ScopeRef.warehouse(ID).type()).isEqualTo(ScopeType.WAREHOUSE);
    }

    @Test
    @DisplayName("type is part of identity — the same id at two levels is two different scopes")
    void typeIsPartOfIdentity() {
        // If this ever became false, a branch grant would satisfy a warehouse check.
        assertThat(ScopeRef.branch(ID)).isNotEqualTo(ScopeRef.warehouse(ID));
        assertThat(ScopeRef.branch(ID)).isEqualTo(ScopeRef.branch(ID));
    }

    @Test
    @DisplayName("equal scopes hash equally, so set membership works")
    void hashesForSetMembership() {
        // holds() is a set lookup. If this broke, authorization would deny valid grants.
        assertThat(ScopeRef.warehouse(ID)).hasSameHashCodeAs(ScopeRef.warehouse(ID));
        assertThat(java.util.Set.of(ScopeRef.warehouse(ID))).contains(ScopeRef.warehouse(ID));
    }

    @Test
    @DisplayName("rejects null parts rather than creating a scope that matches nothing")
    void rejectsNulls() {
        assertThatThrownBy(() -> new ScopeRef(null, ID)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new ScopeRef(ScopeType.BRANCH, null))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("isOfType answers without exposing the enum to callers")
    void isOfType() {
        assertThat(ScopeRef.branch(ID).isOfType(ScopeType.BRANCH)).isTrue();
        assertThat(ScopeRef.branch(ID).isOfType(ScopeType.WAREHOUSE)).isFalse();
    }

    @Test
    @DisplayName("renders for logs")
    void rendering() {
        assertThat(ScopeRef.warehouse(ID)).hasToString("WAREHOUSE:" + ID);
    }
}
