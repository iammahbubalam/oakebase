package com.oakebase.sales.internal.persistence;

import com.oakebase.sales.internal.domain.RecurringOrderTemplate;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

/** Module-private. */
public interface RecurringOrderTemplateRepository extends JpaRepository<RecurringOrderTemplate, UUID> {

    List<RecurringOrderTemplate> findByOrganizationIdAndCustomerIdOrderByCreatedAtDesc(
            UUID organizationId, UUID customerId);
}
