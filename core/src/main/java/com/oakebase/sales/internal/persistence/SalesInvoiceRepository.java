package com.oakebase.sales.internal.persistence;

import com.oakebase.sales.internal.domain.SalesInvoice;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

/** Module-private. */
public interface SalesInvoiceRepository extends JpaRepository<SalesInvoice, UUID> {

    /** A page's documents with their lines in one query — the list endpoint's second step (core plan 18e). */
    @Query("select distinct d from SalesInvoice d left join fetch d.lines where d.id in :ids")
    List<SalesInvoice> findAllWithLinesByIdIn(Collection<UUID> ids);
}
