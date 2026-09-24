package com.oakebase.sales.internal.persistence;

import com.oakebase.sales.api.type.RecurringOrderTemplateStatus;
import com.oakebase.sales.internal.domain.RecurringOrderTemplate;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Module-private. */
public interface RecurringOrderTemplateRepository extends JpaRepository<RecurringOrderTemplate, UUID> {

    /** Slots fetched with them — the response lists every template's slots. */
    @EntityGraph(attributePaths = "slots")
    List<RecurringOrderTemplate> findByOrganizationIdAndCustomerIdOrderByCreatedAtDesc(
            UUID organizationId, UUID customerId);

    boolean existsByOrganizationIdAndCustomerIdAndStatusNot(UUID organizationId, UUID customerId,
                                                            RecurringOrderTemplateStatus status);

    /** Every template of one status in an organization, slots fetched with them — the due list
     *  reads every one, so a lazy load per template would be one query each. */
    @Query("""
            select distinct t from RecurringOrderTemplate t left join fetch t.slots
            where t.organizationId = :organizationId and t.status = :status
            """)
    List<RecurringOrderTemplate> findWithSlots(UUID organizationId, RecurringOrderTemplateStatus status);

    /** Preparing a date's draft holds this lock until commit, so two staff pressing "prepare" for
     *  the same customer at once make one draft, not a unique-index failure. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select t from RecurringOrderTemplate t where t.id = :id")
    Optional<RecurringOrderTemplate> findForUpdate(UUID id);
}
