package com.oakebase.accounting.internal.persistence;

import com.oakebase.accounting.internal.domain.PaymentTerm;
import com.oakebase.shared.Code;
import com.oakebase.shared.LifecycleStatus;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Module-private. */
public interface PaymentTermRepository extends JpaRepository<PaymentTerm, UUID> {

    boolean existsByOrganizationIdAndCode(UUID organizationId, Code code);

    Optional<PaymentTerm> findByIdAndOrganizationId(UUID id, UUID organizationId);

    /** The owning organization, without loading the term - to authorize before anything else is read. */
    @Query("select t.organizationId from PaymentTerm t where t.id = :id")
    Optional<UUID> findOrganizationIdById(UUID id);

    /** Keyset page by id (time-ordered), optionally one status. {@code afterId} null = first page. */
    @Query("""
            select t from PaymentTerm t where t.organizationId = :organizationId
              and (:status is null or t.status = :status)
              and (:afterId is null or t.id > :afterId)
            order by t.id asc""")
    List<PaymentTerm> page(UUID organizationId, LifecycleStatus status, UUID afterId, Limit limit);
}
