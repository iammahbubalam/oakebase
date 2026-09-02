package com.oakebase.identity.internal.persistence;

import com.oakebase.identity.internal.domain.Role;
import com.oakebase.shared.Code;
import com.oakebase.shared.LifecycleStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Module-private. */
public interface RoleRepository extends JpaRepository<Role, UUID> {

    Optional<Role> findByCode(Code code);

    boolean existsByCode(Code code);

    List<Role> findByStatusOrderByCodeAsc(LifecycleStatus status);
}
