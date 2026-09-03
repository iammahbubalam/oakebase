package com.oakebase.catalog.internal.persistence;

import com.oakebase.catalog.internal.domain.PriceList;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;

/** Module-private. */
public interface PriceListRepository extends JpaRepository<PriceList, UUID> {

    Optional<PriceList> findByOrganizationIdAndProductId(UUID organizationId, UUID productId);

    /**
     * Atomic first-write, for {@code PriceListService.set}. Two callers racing to set the first
     * price for one product both pass the entity-level "does a row exist" check before either
     * commits; without a database-enforced race closer, both would insert and one would fail with a
     * raw constraint violation reported as a generic conflict. {@code ON CONFLICT ... DO NOTHING}
     * makes the database the single point of truth: exactly one caller inserts, and the loser's
     * return value of {@code 0} tells the service to fall back to the ordinary versioned-update path
     * — which is correct, because a row now genuinely exists to be updated.
     *
     * @return 1 if this call inserted the row, 0 if another writer already had
     */
    @Modifying
    @Query(value = """
            INSERT INTO catalog.price_list (organization_id, product_id, price)
            VALUES (:organizationId, :productId, :price)
            ON CONFLICT (organization_id, product_id) DO NOTHING
            """, nativeQuery = true)
    int insertIfAbsent(@Param("organizationId") UUID organizationId,
                       @Param("productId") UUID productId, @Param("price") BigDecimal price);
}
