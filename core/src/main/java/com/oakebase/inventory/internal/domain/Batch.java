package com.oakebase.inventory.internal.domain;

import com.oakebase.inventory.api.type.BatchStatus;
import com.oakebase.platform.api.error.DomainException;
import com.oakebase.platform.api.jpa.AuditableEntity;
import com.oakebase.shared.Text;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import java.time.LocalDate;
import java.util.Objects;
import java.util.UUID;

import static com.oakebase.inventory.internal.error.InventoryError.BATCH_ALREADY_ACTIVE;
import static com.oakebase.inventory.internal.error.InventoryError.BATCH_EXPIRED;
import static com.oakebase.inventory.internal.error.InventoryError.BATCH_NOT_ACTIVE;

/**
 * Master-data-shaped, not append-only — {@code manufacturedOn}/{@code expiresOn} are corrected the
 * way any other master-data field is, and status moves between three states rather than the usual
 * active/archived two, which is why this extends {@link AuditableEntity} directly rather than
 * {@code LifecycleEntity}: that base class hard-codes {@code shared.LifecycleStatus} and a
 * {@code Code}, neither of which fits a batch.
 */
@Entity
@Table(name = "batch", schema = "inventory")
public class Batch extends AuditableEntity {

    @Column(name = "product_id", nullable = false, updatable = false)
    private UUID productId;

    @Column(name = "batch_no", nullable = false, length = 50, updatable = false)
    private String batchNo;

    @Column(name = "manufactured_on")
    private LocalDate manufacturedOn;

    @Column(name = "expires_on")
    private LocalDate expiresOn;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private BatchStatus status = BatchStatus.ACTIVE;

    protected Batch() {
    }

    private Batch(UUID productId, String batchNo, LocalDate manufacturedOn, LocalDate expiresOn) {
        this.productId = Objects.requireNonNull(productId, "productId");
        this.batchNo = Text.atMost(Text.required(batchNo, "batchNo"), 50, "batchNo");
        this.manufacturedOn = manufacturedOn;
        this.expiresOn = requireExpiryNotBeforeManufacture(manufacturedOn, expiresOn);
    }

    public static Batch create(UUID productId, String batchNo, LocalDate manufacturedOn,
                               LocalDate expiresOn) {
        return new Batch(productId, batchNo, manufacturedOn, expiresOn);
    }

    private static LocalDate requireExpiryNotBeforeManufacture(LocalDate manufacturedOn,
                                                                LocalDate expiresOn) {
        if (manufacturedOn != null && expiresOn != null && expiresOn.isBefore(manufacturedOn)) {
            throw new IllegalArgumentException(
                    "expiresOn " + expiresOn + " is before manufacturedOn " + manufacturedOn);
        }
        return expiresOn;
    }

    /** A manual hold — e.g. a recall. Refuses an issue from the moment this is called. */
    public void block() {
        if (status == BatchStatus.EXPIRED) {
            throw new DomainException(BATCH_EXPIRED, "an expired batch cannot be blocked or unblocked; it is terminal");
        }
        if (status == BatchStatus.BLOCKED) {
            throw new DomainException(BATCH_NOT_ACTIVE, "batch " + batchNo + " is already blocked");
        }
        status = BatchStatus.BLOCKED;
    }

    /** Lifts a manual hold. Refused once a batch has expired — {@code EXPIRED} is terminal. */
    public void activate() {
        if (status == BatchStatus.EXPIRED) {
            throw new DomainException(BATCH_EXPIRED, "an expired batch cannot be reactivated; it is terminal");
        }
        if (status == BatchStatus.ACTIVE) {
            throw new DomainException(BATCH_ALREADY_ACTIVE, "batch " + batchNo + " is already active");
        }
        status = BatchStatus.ACTIVE;
    }

    /**
     * Called only by {@code BatchExpirySweeper} — no public HTTP or published-API path. A no-op on
     * a batch that is not {@code ACTIVE}: a {@code BLOCKED} batch is deliberately left alone (plan
     * 11 — auto-relabelling a recall as a shelf-life expiry would erase why it's unavailable), and
     * an already-{@code EXPIRED} one is simply already where this was going.
     */
    public void expire() {
        if (status == BatchStatus.ACTIVE) {
            status = BatchStatus.EXPIRED;
        }
    }

    /** Whether an issue may be posted against this batch right now. */
    public void requireIssuable() {
        if (!status.isIssuable()) {
            throw new DomainException(BATCH_NOT_ACTIVE,
                    "batch " + batchNo + " is " + status + " and cannot be issued from");
        }
    }

    public UUID getProductId() {
        return productId;
    }

    public String getBatchNo() {
        return batchNo;
    }

    public LocalDate getManufacturedOn() {
        return manufacturedOn;
    }

    public LocalDate getExpiresOn() {
        return expiresOn;
    }

    public BatchStatus getStatus() {
        return status;
    }
}
