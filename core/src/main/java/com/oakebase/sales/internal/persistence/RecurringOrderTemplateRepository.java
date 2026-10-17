package com.oakebase.sales.internal.persistence;

import com.oakebase.sales.api.type.RecurringOrderTemplateStatus;
import com.oakebase.sales.internal.domain.RecurringOrderTemplate;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Module-private. */
public interface RecurringOrderTemplateRepository extends JpaRepository<RecurringOrderTemplate, UUID> {

    /** Slots fetched with them — the response lists every template's slots. */
    @EntityGraph(attributePaths = "slots")
    List<RecurringOrderTemplate> findByIdIn(Collection<UUID> ids);

    boolean existsByOrganizationIdAndCustomerIdAndStatusNot(UUID organizationId, UUID customerId,
                                                            RecurringOrderTemplateStatus status);

    /** Every template of one status in an organization, slots fetched with them — the due list
     *  reads every one, so a lazy load per template would be one query each. */
    @Query("""
            select distinct t from RecurringOrderTemplate t left join fetch t.slots
            where t.organizationId = :organizationId and t.status = :status
            """)
    List<RecurringOrderTemplate> findWithSlots(UUID organizationId, RecurringOrderTemplateStatus status);

    /**
     * {@link #findWithSlots} for the given locations only (core plan 30): a read scoped to a few places must not pay for
     * every standing order in the company. {@code locationIds} is never empty (callers return early for no reach).
     */
    @Query("""
            select distinct t from RecurringOrderTemplate t left join fetch t.slots
            where t.organizationId = :organizationId and t.status = :status and t.locationId in :locationIds
            """)
    List<RecurringOrderTemplate> findWithSlotsAt(UUID organizationId, RecurringOrderTemplateStatus status,
                                                 Collection<UUID> locationIds);

    /** Preparing a date's draft holds this lock until commit, so two staff pressing "prepare" for
     *  the same customer at once make one draft, not a unique-index failure. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select t from RecurringOrderTemplate t where t.id = :id")
    Optional<RecurringOrderTemplate> findForUpdate(UUID id);

    /**
     * One page of template ids, newest first by (createdAt, id) — core plan 18. Ids only: paging
     * the slots fetch would page in memory, so the caller loads the page with {@link #findByIdIn}.
     * Two queries, not one {@code :after is null or ...}: Postgres cannot type a null timestamp parameter.
     */
    @Query("""
            select t.id from RecurringOrderTemplate t
            where t.organizationId = :organizationId and t.customerId = :customerId
            order by t.createdAt desc, t.id desc""")
    List<UUID> firstPageIds(UUID organizationId, UUID customerId, Limit limit);

    @Query("""
            select t.id from RecurringOrderTemplate t
            where t.organizationId = :organizationId and t.customerId = :customerId
              and (t.createdAt < :afterAt or (t.createdAt = :afterAt and t.id < :afterId))
            order by t.createdAt desc, t.id desc""")
    List<UUID> pageIdsAfter(UUID organizationId, UUID customerId, Instant afterAt, UUID afterId, Limit limit);
}
