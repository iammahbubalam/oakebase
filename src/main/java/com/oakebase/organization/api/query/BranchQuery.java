package com.oakebase.organization.api.query;

import com.oakebase.organization.api.view.BranchView;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface BranchQuery {

    Optional<BranchView> findById(UUID id);

    boolean existsAndActive(UUID id);

    List<BranchView> findByOrganization(UUID organizationId);
}
