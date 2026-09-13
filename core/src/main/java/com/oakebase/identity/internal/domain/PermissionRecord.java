package com.oakebase.identity.internal.domain;

import com.oakebase.platform.api.security.Permission;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;

/**
 * A permission as stored — the queryable projection of an enum constant declared in some module.
 *
 * <p>Named {@code PermissionRecord} rather than {@code Permission} on purpose: the interface in
 * {@code platform.api.security} is the real concept, and this is only its shadow in a table. Two
 * types with the same name would have every reader checking which one an import meant.
 *
 * <p>Exists at all because the future custom-role screen needs a list to show and
 * {@code role_permission} needs something to reference. The enum stays the source of truth.
 *
 * <p><strong>Never deleted.</strong> A code no module declares any more is marked {@link #stale};
 * removing the row would silently strip that permission from every role holding it.
 */
@Entity
@Table(name = "permission", schema = "identity")
public class PermissionRecord {

    @Id
    @Column(name = "code", nullable = false, length = 100, updatable = false)
    private String code;

    @Column(name = "module", nullable = false, length = 50)
    private String module;

    @Column(name = "description", nullable = false, length = 500)
    private String description;

    @Column(name = "stale", nullable = false)
    private boolean stale;

    @Column(name = "synced_at", nullable = false)
    private Instant syncedAt;

    protected PermissionRecord() {
    }

    private PermissionRecord(Permission permission) {
        this.code = permission.code();
        this.module = permission.module();
        this.description = permission.description();
        this.stale = false;
        this.syncedAt = Instant.now();
    }

    public static PermissionRecord from(Permission permission) {
        return new PermissionRecord(permission);
    }

    /** Re-declared by its module: refresh the wording and clear any stale mark. */
    public void refreshFrom(Permission permission) {
        this.module = permission.module();
        this.description = permission.description();
        this.stale = false;
        this.syncedAt = Instant.now();
    }

    public boolean describedBy(Permission permission) {
        return module.equals(permission.module()) && description.equals(permission.description());
    }

    public String getCode() {
        return code;
    }

    public String getModule() {
        return module;
    }

    public String getDescription() {
        return description;
    }

    public boolean isStale() {
        return stale;
    }

    public Instant getSyncedAt() {
        return syncedAt;
    }

    @Override
    public String toString() {
        return code + (stale ? " (stale)" : "");
    }
}
