package com.oakebase.accounting.internal.persistence;

import com.oakebase.accounting.api.type.AccountRole;
import com.oakebase.accounting.internal.domain.PostingRule;
import com.oakebase.shared.LifecycleStatus;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Module-private. */
public interface PostingRuleRepository extends JpaRepository<PostingRule, UUID> {

    /** The rules account determination chooses among for one role. */
    List<PostingRule> findByOrganizationIdAndRoleAndStatus(UUID organizationId, AccountRole role, LifecycleStatus status);

    /** Whether an active rule still points at the account - it may not be archived or made a heading while one does. */
    boolean existsByAccountIdAndStatus(UUID accountId, LifecycleStatus status);

    /** The owning organization, without loading the rule - to authorize before anything else is read. */
    @Query("select r.organizationId from PostingRule r where r.id = :id")
    Optional<UUID> findOrganizationIdById(UUID id);

    /** Keyset page by id (time-ordered), optionally one role and one status. {@code afterId} null = first page. */
    @Query("""
            select r from PostingRule r where r.organizationId = :organizationId
              and (:role is null or r.role = :role)
              and (:status is null or r.status = :status)
              and (:afterId is null or r.id > :afterId)
            order by r.id asc""")
    List<PostingRule> page(UUID organizationId, AccountRole role, LifecycleStatus status, UUID afterId, Limit limit);
}
