package com.oakebase.customer.internal.persistence;

import com.oakebase.customer.api.type.CustomerStage;
import com.oakebase.customer.api.view.CustomerSummary;
import com.oakebase.customer.internal.domain.Customer;
import com.oakebase.shared.Code;
import com.oakebase.shared.LifecycleStatus;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Module-private. */
public interface CustomerRepository extends JpaRepository<Customer, UUID> {

    boolean existsByOrganizationIdAndCode(UUID organizationId, Code code);

    boolean existsByOrganizationIdAndBin(UUID organizationId, String bin);

    boolean existsByOrganizationIdAndExternalReference(UUID organizationId, String externalReference);

    /** The live customer holding this number, if any — archived ones have released it.
     *  {@code phone} already normalized ({@code PhoneNumber}). */
    Optional<Customer> findByOrganizationIdAndPhoneAndStatus(UUID organizationId, String phone,
                                                             LifecycleStatus status);

    boolean existsByIdAndStatus(UUID id, LifecycleStatus status);

    @Query("select c.organizationId from Customer c where c.id = :id")
    Optional<UUID> findOrganizationIdById(UUID id);

    @Query("select c.creditLimit from Customer c where c.id = :id")
    Optional<java.math.BigDecimal> findCreditLimitById(UUID id);

    /** Keyset page by (code, id), optionally one stage — core plan 18. {@code afterCode} null = first page. */
    @Query("""
            select c from Customer c where c.organizationId = :organizationId
              and (:stage is null or c.stage = :stage)
              and (:afterCode is null or c.code > :afterCode or (c.code = :afterCode and c.id > :afterId))
            order by c.code asc, c.id asc""")
    List<Customer> page(UUID organizationId, CustomerStage stage, Code afterCode, UUID afterId, Limit limit);

    /** Backs {@code summariesOf} — one {@code IN} query, the primary key serves it. */
    @Query("select new com.oakebase.customer.api.view.CustomerSummary(e.id, e.code, e.name) from Customer e where e.id in :ids")
    List<CustomerSummary> summariesByIdIn(Collection<UUID> ids);
}
