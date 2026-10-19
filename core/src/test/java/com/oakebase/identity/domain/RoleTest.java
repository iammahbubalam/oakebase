package com.oakebase.identity.domain;

import com.oakebase.identity.internal.domain.Role;
import com.oakebase.platform.api.error.DomainException;
import com.oakebase.shared.Code;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * A system role (SUPER_ADMIN) can be neither edited nor archived (owner's rule, 2026-10-20: the super admin role is permanent).
 *
 * <p>The HTTP endpoints rarely get this far - a platform-wide role is not found through an organization-bound path, which answers
 * 404 first - so a test through the API would stay green even with this guard deleted (found by a mutation check). The aggregate
 * is the last line, and is asserted on its own.
 */
@DisplayName("Role")
class RoleTest {

    private static final UUID ORGANIZATION = UUID.fromString("01900000-0000-7000-8000-000000000001");

    @Test
    @DisplayName("a system role cannot be edited, even to the same content")
    void systemRoleCannotBeEdited() {
        Role superAdmin = Role.createSystem(Code.of("SUPER_ADMIN"), "Super Admin", "everything", Set.of("IDENTITY.USER_READ"));

        assertThatThrownBy(() -> superAdmin.update("Harmless", "x", Set.of("IDENTITY.USER_READ")))
                .isInstanceOfSatisfying(DomainException.class,
                        e -> assertThat(e.errorCode().code()).isEqualTo("IDENTITY.ROLE_IS_SYSTEM"));
    }

    @Test
    @DisplayName("a system role cannot be archived")
    void systemRoleCannotBeArchived() {
        Role superAdmin = Role.createSystem(Code.of("SUPER_ADMIN"), "Super Admin", "everything", Set.of("IDENTITY.USER_READ"));

        assertThatThrownBy(superAdmin::archive)
                .isInstanceOfSatisfying(DomainException.class,
                        e -> assertThat(e.errorCode().code()).isEqualTo("IDENTITY.ROLE_IS_SYSTEM"));
    }

    @Test
    @DisplayName("control: an organization's own role can be edited and archived")
    void ordinaryRoleCan() {
        Role clerk = Role.create(ORGANIZATION, Code.of("CLERK"), "Clerk", "d", Set.of("IDENTITY.USER_READ"));

        assertThatCode(() -> clerk.update("Senior clerk", "d", Set.of("IDENTITY.USER_READ"))).doesNotThrowAnyException();
        assertThatCode(clerk::archive).doesNotThrowAnyException();
    }
}
