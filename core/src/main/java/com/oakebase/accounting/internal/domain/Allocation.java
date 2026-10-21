package com.oakebase.accounting.internal.domain;

import com.oakebase.accounting.api.type.PartyType;
import com.oakebase.platform.api.error.DomainException;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UuidGenerator;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

import static com.oakebase.accounting.internal.error.AccountingError.ALLOCATION_ACCOUNT_MISMATCH;
import static com.oakebase.accounting.internal.error.AccountingError.ALLOCATION_EXCEEDS_OPEN;
import static com.oakebase.accounting.internal.error.AccountingError.ALLOCATION_PARTY_MISMATCH;

/**
 * A match between two open items of one party on one control account, for an amount (core plan 43, X3): one debit item
 * against one credit item. Append-only, {@code journal_entry}'s shape - no {@code AuditableEntity}, no setter, no update;
 * the database's {@code allocation_append_only} trigger is the real guarantee. Pure matching: it moves no money and posts
 * nothing, and nothing creates one by itself.
 *
 * <p>Undoing a match is a second row, an {@link Kind#UNAPPLY}, that repeats the first in full - there is at most one per
 * match, and it is how a mistake is corrected without rewriting history.
 *
 * <p>Every rule the database re-checks at commit ({@code assert_allocation_sound}) is checked here first, with a clean
 * error: same party, same control account, a debit item against a credit item, and never more than either has open.
 */
@Entity
@Table(name = "allocation", schema = "accounting")
public class Allocation {

    /** Whether a row creates a match or undoes one. */
    public enum Kind {
        APPLY, UNAPPLY
    }

    @Id
    @UuidGenerator(style = UuidGenerator.Style.VERSION_7)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    @Enumerated(EnumType.STRING)
    @Column(name = "party_type", nullable = false, length = 20, updatable = false)
    private PartyType partyType;

    @Column(name = "party_id", nullable = false, updatable = false)
    private UUID partyId;

    @Column(name = "control_account_id", nullable = false, updatable = false)
    private UUID controlAccountId;

    @Column(name = "debit_line_id", nullable = false, updatable = false)
    private UUID debitLineId;

    @Column(name = "credit_line_id", nullable = false, updatable = false)
    private UUID creditLineId;

    @Column(name = "amount", nullable = false, updatable = false)
    private BigDecimal amount;

    @Column(name = "currency_code", nullable = false, length = 3, updatable = false)
    private String currencyCode;

    @Enumerated(EnumType.STRING)
    @Column(name = "kind", nullable = false, length = 10, updatable = false)
    private Kind kind;

    @Column(name = "unapply_of_id", updatable = false)
    private UUID unapplyOfId;

    @CreationTimestamp
    @Column(name = "allocated_at", nullable = false, updatable = false)
    private Instant allocatedAt;

    @Column(name = "allocated_by", updatable = false)
    private UUID allocatedBy;

    protected Allocation() {
    }

    private Allocation(OpenItem debitItem, OpenItem creditItem, BigDecimal amount, Kind kind, UUID unapplyOfId,
                       UUID allocatedBy) {
        this.organizationId = debitItem.organizationId();
        this.partyType = debitItem.partyType();
        this.partyId = debitItem.partyId();
        this.controlAccountId = debitItem.accountId();
        this.debitLineId = debitItem.lineId();
        this.creditLineId = creditItem.lineId();
        this.amount = amount;
        this.currencyCode = "BDT";
        this.kind = kind;
        this.unapplyOfId = unapplyOfId;
        this.allocatedBy = allocatedBy;
    }

    /** The row that undoes {@code origin}: everything it says, repeated, marked as the undo. */
    private Allocation(Allocation origin, UUID allocatedBy) {
        this.organizationId = origin.organizationId;
        this.partyType = origin.partyType;
        this.partyId = origin.partyId;
        this.controlAccountId = origin.controlAccountId;
        this.debitLineId = origin.debitLineId;
        this.creditLineId = origin.creditLineId;
        this.amount = origin.amount;
        this.currencyCode = origin.currencyCode;
        this.kind = Kind.UNAPPLY;
        this.unapplyOfId = origin.id;
        this.allocatedBy = allocatedBy;
    }

    /**
     * Matches {@code amount} of a debit item against a credit item.
     *
     * @throws DomainException {@code ALLOCATION_PARTY_MISMATCH}, {@code ALLOCATION_ACCOUNT_MISMATCH} or
     *                         {@code ALLOCATION_EXCEEDS_OPEN}; nothing is built in any of those cases
     */
    public static Allocation apply(OpenItem debitItem, OpenItem creditItem, BigDecimal amount, UUID allocatedBy) {
        Objects.requireNonNull(debitItem, "debitItem");
        Objects.requireNonNull(creditItem, "creditItem");
        if (amount == null || amount.signum() <= 0) {
            throw new IllegalArgumentException("amount must be positive");
        }
        if (!debitItem.debit() || creditItem.debit()) {
            throw new IllegalArgumentException("a debit item is matched against a credit item, not two of a kind");
        }
        if (debitItem.lineId().equals(creditItem.lineId())) {
            throw new IllegalArgumentException("an item cannot be matched against itself");
        }
        if (!debitItem.organizationId().equals(creditItem.organizationId())
                || debitItem.partyType() != creditItem.partyType() || !debitItem.partyId().equals(creditItem.partyId())) {
            throw new DomainException(ALLOCATION_PARTY_MISMATCH,
                    "the two items belong to different parties (or organizations) and cannot be matched");
        }
        if (!debitItem.accountId().equals(creditItem.accountId())) {
            throw new DomainException(ALLOCATION_ACCOUNT_MISMATCH,
                    "the two items are on different control accounts and cannot be matched");
        }
        BigDecimal room = debitItem.open().min(creditItem.open());
        if (amount.compareTo(room) > 0) {
            throw new DomainException(ALLOCATION_EXCEEDS_OPEN,
                    "matching " + amount.toPlainString() + " is more than the " + room.toPlainString()
                            + " one of the two items still has open");
        }
        return new Allocation(debitItem, creditItem, amount, Kind.APPLY, null, allocatedBy);
    }

    /**
     * Undoes a match in full: a new row that repeats it. Matches are never edited or deleted, and a match is undone whole -
     * to take back part of it, undo it and match again for less. The caller checks the match has not been undone already
     * (the database refuses a second undo as well, {@code allocation_unapply_once_idx}).
     *
     * @throws IllegalArgumentException if {@code origin} is itself an undo
     */
    public static Allocation unapply(Allocation origin, UUID allocatedBy) {
        Objects.requireNonNull(origin, "origin");
        if (origin.kind != Kind.APPLY || origin.id == null) {
            throw new IllegalArgumentException("only a saved match can be undone, not an undo");
        }
        return new Allocation(origin, allocatedBy);
    }

    public UUID getId() {
        return id;
    }

    public UUID getOrganizationId() {
        return organizationId;
    }

    public PartyType getPartyType() {
        return partyType;
    }

    public UUID getPartyId() {
        return partyId;
    }

    public UUID getControlAccountId() {
        return controlAccountId;
    }

    public UUID getDebitLineId() {
        return debitLineId;
    }

    public UUID getCreditLineId() {
        return creditLineId;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public String getCurrencyCode() {
        return currencyCode;
    }

    public Kind getKind() {
        return kind;
    }

    public UUID getUnapplyOfId() {
        return unapplyOfId;
    }

    public Instant getAllocatedAt() {
        return allocatedAt;
    }

    public UUID getAllocatedBy() {
        return allocatedBy;
    }

    @Override
    public final boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        return other instanceof Allocation that && id != null && id.equals(that.getId());
    }

    @Override
    public final int hashCode() {
        return Allocation.class.hashCode();
    }
}
