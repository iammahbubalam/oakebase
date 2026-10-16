package com.oakebase.inventory.internal.persistence;

import com.oakebase.inventory.internal.domain.LocationSetting;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

/** Module-private. */
public interface LocationSettingRepository extends JpaRepository<LocationSetting, UUID> {

    /** One column read on the stock-issue path; empty means the location has no row, so the default (deny). */
    @Query("select s.allowNegativeStock from LocationSetting s where s.locationId = :locationId")
    Optional<Boolean> findAllowNegativeStockByLocationId(@Param("locationId") UUID locationId);

    /**
     * Creates the row only if there is none, and says whether it did. Two people saving a location's first
     * settings at the same moment cannot both win: the loser inserts nothing and is told its copy was stale.
     */
    @Modifying
    @Query(value = """
            INSERT INTO inventory.location_setting (location_id, allow_negative_stock)
            VALUES (:locationId, :allowNegativeStock) ON CONFLICT (location_id) DO NOTHING
            """, nativeQuery = true)
    int insertIfAbsent(@Param("locationId") UUID locationId, @Param("allowNegativeStock") boolean allowNegativeStock);
}
