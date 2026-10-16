package com.oakebase.inventory.internal.persistence;

import com.oakebase.inventory.internal.domain.StockCount;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Module-private. */
public interface StockCountRepository extends JpaRepository<StockCount, UUID> {

    /**
     * {@code SELECT ... FOR UPDATE}: editing, posting and cancelling are state changes, and two actors (or one double
     * click) must not both pass the DRAFT check before either writes. The second waits here, then gets the named refusal.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from StockCount c where c.id = :id")
    Optional<StockCount> findForUpdate(UUID id);

    /** A page's counts with their lines in one query. */
    @Query("select distinct c from StockCount c left join fetch c.lines where c.id in :ids")
    List<StockCount> findAllWithLinesByIdIn(Collection<UUID> ids);
}
