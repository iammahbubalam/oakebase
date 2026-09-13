package com.oakebase.catalog.internal.persistence;

import com.oakebase.catalog.internal.domain.TaxCode;
import com.oakebase.shared.Code;
import com.oakebase.shared.LifecycleStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

/** Module-private. */
public interface TaxCodeRepository extends JpaRepository<TaxCode, UUID> {

    boolean existsByCode(Code code);

    List<TaxCode> findAllByOrderByCodeAsc();

    boolean existsByIdAndStatus(UUID id, LifecycleStatus status);
}
