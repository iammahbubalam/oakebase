package com.oakebase.customer.internal.persistence;

import com.oakebase.customer.api.type.CustomerStage;
import com.oakebase.customer.internal.domain.Customer;
import com.oakebase.shared.Code;
import com.oakebase.shared.LifecycleStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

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

    List<Customer> findByOrganizationIdOrderByCodeAsc(UUID organizationId);

    List<Customer> findByOrganizationIdAndStageOrderByCodeAsc(UUID organizationId, CustomerStage stage);

    boolean existsByIdAndStatus(UUID id, LifecycleStatus status);

    @Query("select c.organizationId from Customer c where c.id = :id")
    Optional<UUID> findOrganizationIdById(UUID id);

    @Query("select c.creditLimit from Customer c where c.id = :id")
    Optional<java.math.BigDecimal> findCreditLimitById(UUID id);
}
