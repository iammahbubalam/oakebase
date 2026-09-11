package com.oakebase.accounting.internal.persistence;

import com.oakebase.accounting.api.type.AccountRole;
import com.oakebase.accounting.internal.domain.LedgerAccount;
import com.oakebase.shared.Code;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Module-private. Named {@code LedgerAccountRepository} — {@code identity} owns {@code AccountRepository}. */
public interface LedgerAccountRepository extends JpaRepository<LedgerAccount, UUID> {

    boolean existsByOrganizationIdAndCode(UUID organizationId, Code code);

    boolean existsByOrganizationIdAndRole(UUID organizationId, AccountRole role);

    Optional<LedgerAccount> findByOrganizationIdAndRole(UUID organizationId, AccountRole role);

    List<LedgerAccount> findByOrganizationIdOrderByCodeAsc(UUID organizationId);

    /** The owning organization, without loading the account — for the parent same-org check. */
    @Query("select a.organizationId from LedgerAccount a where a.id = :id")
    Optional<UUID> findOrganizationIdById(UUID id);

    /** The parent id, without loading the account — for the ancestor-cycle walk on re-parent. */
    @Query("select a.parentId from LedgerAccount a where a.id = :id")
    Optional<UUID> findParentIdById(UUID id);
}
