package com.oakebase.accounting.internal.persistence;

import com.oakebase.accounting.api.type.AccountRole;
import com.oakebase.accounting.internal.domain.LedgerAccount;
import com.oakebase.shared.Code;
import com.oakebase.shared.LifecycleStatus;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Module-private. Named {@code LedgerAccountRepository} — {@code identity} owns {@code AccountRepository}. */
public interface LedgerAccountRepository extends JpaRepository<LedgerAccount, UUID> {

    /** Whether the organization has any account at all — the default chart's idempotency check. */
    boolean existsByOrganizationId(UUID organizationId);

    boolean existsByOrganizationIdAndCode(UUID organizationId, Code code);

    boolean existsByOrganizationIdAndRole(UUID organizationId, AccountRole role);

    Optional<LedgerAccount> findByOrganizationIdAndRole(UUID organizationId, AccountRole role);


    /** The owning organization, without loading the account — for the parent same-org check. */
    @Query("select a.organizationId from LedgerAccount a where a.id = :id")
    Optional<UUID> findOrganizationIdById(UUID id);

    /** The parent id, without loading the account — for the ancestor-cycle walk on re-parent. */
    @Query("select a.parentId from LedgerAccount a where a.id = :id")
    Optional<UUID> findParentIdById(UUID id);

    /** Keyset page by (code, id), optionally one status — core plan 18. {@code afterCode} null = first page. */
    @Query("""
            select a from LedgerAccount a where a.organizationId = :organizationId
              and (:status is null or a.status = :status)
              and (:afterCode is null or a.code > :afterCode or (a.code = :afterCode and a.id > :afterId))
            order by a.code asc, a.id asc""")
    List<LedgerAccount> page(UUID organizationId, LifecycleStatus status, Code afterCode, UUID afterId, Limit limit);
}
