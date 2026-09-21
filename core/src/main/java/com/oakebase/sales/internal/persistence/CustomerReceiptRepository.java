package com.oakebase.sales.internal.persistence;

import com.oakebase.sales.internal.domain.CustomerReceipt;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

/** Module-private. */
public interface CustomerReceiptRepository extends JpaRepository<CustomerReceipt, UUID> {
}
