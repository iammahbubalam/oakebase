package com.oakebase.organization.api.query;

import com.oakebase.organization.api.view.BranchSummary;
import com.oakebase.organization.api.view.BranchView;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

public interface BranchQuery {

    Optional<BranchView> findById(UUID id);

    boolean existsAndActive(UUID id);

    List<BranchView> findByOrganization(UUID organizationId);

    /**
     * Code and name for each id that exists — in one query, however many ids (core plan 19a), so a
     * page of documents costs one lookup per referenced type, not one per row. Ids that do not exist
     * are simply absent from the map; an empty collection runs no query. No permission check, like
     * every published query here: the calling service has already authorized its caller for the
     * document that references these ids.
     */
    Map<UUID, BranchSummary> summariesOf(Collection<UUID> ids);
}
