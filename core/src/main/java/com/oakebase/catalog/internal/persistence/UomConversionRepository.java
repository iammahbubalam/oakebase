package com.oakebase.catalog.internal.persistence;

import com.oakebase.catalog.internal.domain.UomConversion;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

/** Module-private. */
public interface UomConversionRepository extends JpaRepository<UomConversion, UUID> {

    boolean existsByProductIdAndFromUomIdAndToUomId(UUID productId, UUID fromUomId, UUID toUomId);

    List<UomConversion> findByProductId(UUID productId);
}
