package com.oakebase.purchasing.internal.persistence;

import com.oakebase.purchasing.internal.domain.SupplierInvoice;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

/** Module-private. */
public interface SupplierInvoiceRepository extends JpaRepository<SupplierInvoice, UUID> {

    /** A page's documents with their lines in one query — the list endpoint's second step (core plan 18e). */
    @Query("select distinct d from SupplierInvoice d left join fetch d.lines where d.id in :ids")
    List<SupplierInvoice> findAllWithLinesByIdIn(Collection<UUID> ids);
}
