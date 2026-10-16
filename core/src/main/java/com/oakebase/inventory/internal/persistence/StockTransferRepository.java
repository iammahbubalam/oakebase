package com.oakebase.inventory.internal.persistence;

import com.oakebase.inventory.internal.domain.StockTransfer;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Module-private. */
public interface StockTransferRepository extends JpaRepository<StockTransfer, UUID> {

    /**
     * {@code SELECT ... FOR UPDATE}: dispatch, receive, reject and cancel are each a state change, and
     * two actors (or one double click) must not both pass the status check before either writes. The
     * second one waits here, then finds the transfer already moved on and gets the named refusal.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select t from StockTransfer t where t.id = :id")
    Optional<StockTransfer> findForUpdate(UUID id);

    /** A page's transfers with their lines in one query — the list endpoint's second step. */
    @Query("select distinct t from StockTransfer t left join fetch t.lines where t.id in :ids")
    List<StockTransfer> findAllWithLinesByIdIn(Collection<UUID> ids);
}
