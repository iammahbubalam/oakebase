package com.oakebase.shared.jpa;

import com.oakebase.shared.Code;
import com.oakebase.shared.LifecycleStatus;
import jakarta.persistence.Column;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.MappedSuperclass;

/**
 * Master data: something with an immutable {@link Code}, an active/archived lifecycle, and no
 * hard delete.
 *
 * <p>Separate from {@link AuditableEntity} because not every persistent thing has a lifecycle.
 * Ledger rows are append-only and have no status at all — a stock movement is never "archived",
 * it is offset by another movement. Extending this from a ledger row would be a category error.
 *
 * <p>{@code code} is declared here with no setter, which is the whole enforcement of rule "codes
 * are immutable": there is simply no path to change it after construction.
 */
@MappedSuperclass
public abstract class LifecycleEntity extends AuditableEntity {

    @Column(name = "code", nullable = false, length = Code.MAX_LENGTH, updatable = false)
    private Code code;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private LifecycleStatus status = LifecycleStatus.ACTIVE;

    protected LifecycleEntity() {
    }

    protected LifecycleEntity(Code code) {
        this.code = java.util.Objects.requireNonNull(code, "code");
    }

    public Code getCode() {
        return code;
    }

    public LifecycleStatus getStatus() {
        return status;
    }

    public boolean isActive() {
        return status.isActive();
    }

    /**
     * Cross-aggregate preconditions — "has no active children" — belong to the application
     * service, because they span aggregates and need a repository to answer.
     *
     * @throws IllegalStateException if already archived
     */
    public void archive() {
        if (status == LifecycleStatus.ARCHIVED) {
            throw new IllegalStateException(describe() + " is already archived");
        }
        status = LifecycleStatus.ARCHIVED;
    }

    /** @throws IllegalStateException if already active */
    public void activate() {
        if (status == LifecycleStatus.ACTIVE) {
            throw new IllegalStateException(describe() + " is already active");
        }
        status = LifecycleStatus.ACTIVE;
    }

    /** Guards every mutating operation: archived master data is read-only. */
    protected void requireActive() {
        if (!isActive()) {
            throw new IllegalStateException(describe() + " is archived and cannot be edited");
        }
    }

    /** Used in error messages. Defaults to {@code Type CODE}. */
    protected String describe() {
        return getClass().getSimpleName() + " " + code;
    }
}
