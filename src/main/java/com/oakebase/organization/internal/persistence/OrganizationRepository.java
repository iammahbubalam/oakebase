package com.oakebase.organization.internal.persistence;

import com.oakebase.organization.internal.domain.Organization;
import com.oakebase.shared.Code;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

/** Module-private. */
public interface OrganizationRepository extends JpaRepository<Organization, UUID> {

    Optional<Organization> findByCode(Code code);

    boolean existsByCode(Code code);
}
