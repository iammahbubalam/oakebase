package com.oakebase.catalog.internal.persistence;

import com.oakebase.catalog.internal.domain.Uom;
import com.oakebase.shared.Code;
import com.oakebase.shared.LifecycleStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

/** Module-private. */
public interface UomRepository extends JpaRepository<Uom, UUID> {

    boolean existsByCode(Code code);

    List<Uom> findAllByOrderByCodeAsc();

    boolean existsByIdAndStatus(UUID id, LifecycleStatus status);
}
