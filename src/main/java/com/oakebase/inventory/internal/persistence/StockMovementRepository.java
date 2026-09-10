package com.oakebase.inventory.internal.persistence;

import com.oakebase.inventory.internal.domain.StockMovement;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

/**
 * Module-private. Paging through the ledger (the {@code GET /movements} endpoint) is done with
 * {@code JdbcTemplate} directly in the service, the same choice {@code AuditLogQuery} already
 * made for its append-only table — keyset pagination over a mix of optional filters reads more
 * plainly as one parameterised SQL string than as a {@code Specification}.
 */
public interface StockMovementRepository extends JpaRepository<StockMovement, UUID> {
}
