package com.oakebase.inventory.api.query;

import com.oakebase.inventory.api.view.BatchView;

import java.util.Optional;
import java.util.UUID;

public interface BatchQuery {

    Optional<BatchView> findById(UUID id);

    /** {@code ACTIVE} only — {@code EXPIRED}/{@code BLOCKED} do not count as usable. */
    boolean existsAndActive(UUID id);
}
