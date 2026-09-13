package com.oakebase.identity.internal.service;

import com.oakebase.identity.internal.domain.PermissionRecord;
import com.oakebase.identity.internal.persistence.PermissionRepository;
import com.oakebase.platform.api.security.Permission;
import com.oakebase.platform.api.security.PermissionCatalog;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Copies every module's declared permissions into {@code identity.permission} at startup.
 *
 * <p>This is how {@code identity} learns the full permission set without importing a single
 * business module — it never sees {@code InventoryPermission}, only a {@link PermissionCatalog}
 * bean that Spring handed it. Adding a module costs one enum and one bean, and nothing here
 * changes. That property is the point of the whole design.
 *
 * <p>Runs on {@link ApplicationReadyEvent} rather than {@code @PostConstruct}: Flyway must have
 * migrated first, and a bean that writes to a table during construction is a startup ordering bug
 * waiting for someone to add a dependency.
 */
@Service
public class PermissionSyncService {

    private static final Logger log = LoggerFactory.getLogger(PermissionSyncService.class);

    private final List<PermissionCatalog> catalogs;
    private final PermissionRepository permissions;

    PermissionSyncService(List<PermissionCatalog> catalogs, PermissionRepository permissions) {
        this.catalogs = catalogs;
        this.permissions = permissions;
    }

    /**
     * {@code @Transactional} is repeated here deliberately. Spring's proxy only wraps calls that
     * arrive from outside the bean, and this method's call to {@link #sync()} is a self-invocation —
     * so without it the startup sync runs with no transaction at all, and the {@code @Modifying}
     * query in {@code markStaleExcept} fails with {@code TransactionRequiredException}. Removing
     * this annotation breaks every integration test in the build, because a listener that throws
     * during {@code ApplicationReadyEvent} takes the context down with it.
     */
    @EventListener(ApplicationReadyEvent.class)
    @Transactional
    public void syncOnStartup() {
        SyncResult result = sync();
        log.info("permission catalog synced: {} declared, {} added, {} updated, {} marked stale",
                result.declared(), result.added(), result.updated(), result.markedStale());
    }

    /**
     * Idempotent: safe on every boot, and safe to call twice.
     *
     * <p>Three outcomes, and the third is the one that matters:
     *
     * <ul>
     *   <li>a new code is inserted</li>
     *   <li>a changed description is refreshed, and any stale mark cleared</li>
     *   <li>a code no module declares any more is <strong>marked stale, never deleted</strong> —
     *       deleting it would cascade nothing but would strip the permission from every role
     *       holding it, silently, with no way to notice until someone lost access</li>
     * </ul>
     */
    @Transactional
    public SyncResult sync() {
        Map<String, Permission> declared = declaredPermissions();

        Map<String, PermissionRecord> stored = new HashMap<>();
        permissions.findAll().forEach(record -> stored.put(record.getCode(), record));

        int added = 0;
        int updated = 0;

        for (Permission permission : declared.values()) {
            PermissionRecord record = stored.get(permission.code());
            if (record == null) {
                permissions.save(PermissionRecord.from(permission));
                added++;
            } else if (record.isStale() || !record.describedBy(permission)) {
                record.refreshFrom(permission);
                updated++;
            }
        }

        int markedStale = declared.isEmpty()
                // "not in ()" is not valid SQL, and an empty declaration almost certainly means a
                // wiring failure rather than a genuine removal of every permission in the system.
                // Marking everything stale on a misconfigured boot would be its own outage.
                ? 0
                : permissions.markStaleExcept(declared.keySet());

        return new SyncResult(declared.size(), added, updated, markedStale);
    }

    /**
     * @throws IllegalStateException if two modules declare the same code. A duplicate is not a
     *         cosmetic problem: grants are matched by code string, so one module's permission
     *         would satisfy a check written for the other's. The architecture test catches this at
     *         build time; this is the runtime backstop for a code path the test cannot see.
     */
    private Map<String, Permission> declaredPermissions() {
        Map<String, Permission> byCode = new HashMap<>();
        for (PermissionCatalog catalog : catalogs) {
            for (Permission permission : catalog.permissions()) {
                Permission clash = byCode.putIfAbsent(permission.code(), permission);
                if (clash != null && clash != permission) {
                    throw new IllegalStateException(
                            "duplicate permission code " + permission.code()
                                    + " declared by two modules — grants match by code, so one "
                                    + "would satisfy checks written for the other");
                }
            }
        }
        return byCode;
    }

    /** What the last sync did. Returned so a test can assert it and startup can log it. */
    public record SyncResult(int declared, int added, int updated, int markedStale) {
    }

    /** Every live permission code, for the subset rule in role management. */
    @Transactional(readOnly = true)
    public Set<String> liveCodes() {
        return permissions.findLiveCodes();
    }
}
