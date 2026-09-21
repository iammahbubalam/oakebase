package com.oakebase.sales.internal.persistence;

import com.oakebase.sales.internal.domain.SalesInvoice;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

/** Module-private. */
public interface SalesInvoiceRepository extends JpaRepository<SalesInvoice, UUID> {
}
