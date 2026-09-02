package com.oakebase.identity.internal.persistence;

import com.oakebase.identity.internal.domain.PermissionRecord;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import java.util.Collection;
import java.util.List;
import java.util.Set;

/** Module-private. The queryable projection of every module's declared permissions. */
public interface PermissionRepository extends JpaRepository<PermissionRecord, String> {

    List<PermissionRecord> findByStaleFalseOrderByCodeAsc();

    /**
     * Just the codes of live permissions. A projection rather than loading every row to read one
     * column — this feeds the subset rule on every role edit, and it keeps the caller free of a
     * method reference over an entity, which some null analyses cannot prove safe.
     */
    @Query("select p.code from PermissionRecord p where p.stale = false")
    Set<String> findLiveCodes();

    /**
     * Marks codes that no module declares any more. Deliberately not a delete: removing a row
     * would silently strip the permission from every role holding it, with nothing to say so.
     */
    @Modifying
    @Query("update PermissionRecord p set p.stale = true where p.code not in :liveCodes")
    int markStaleExcept(Collection<String> liveCodes);
}
