package com.oakebase.customer.internal.domain;

import com.oakebase.customer.api.type.InteractionType;
import com.oakebase.platform.api.jpa.AuditableEntity;
import com.oakebase.shared.Text;
import jakarta.persistence.Column;
import jakarta.persistence.EnumType;
import jakarta.persistence.Entity;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * The relationship's history — a visit, a call, an email, a meeting. This is where "I visited a
 * customer" or "I reached out to a new prospect" lives.
 *
 * <p>{@code occurredAt} is required and never defaulted to "now" — a visit is often logged after
 * the fact, and this system owns "when it happened" separately from "when we were told" (rule 9),
 * the same as every ledger movement.
 *
 * <p>Own identity, genuinely edited in place (fixing a typo shortly after logging it) — same shape
 * as {@code CustomerAddress}/{@code CustomerContact} rather than a new append-only ledger: this is
 * a CRM activity note, not one of the five ledgers rule 3 names.
 */
@Entity
@Table(name = "customer_interaction", schema = "customer")
public class CustomerInteraction extends AuditableEntity {

    @Column(name = "customer_id", nullable = false, updatable = false)
    private UUID customerId;

    @Enumerated(EnumType.STRING)
    @Column(name = "interaction_type", nullable = false, length = 20)
    private InteractionType interactionType;

    @Column(name = "occurred_at", nullable = false)
    private Instant occurredAt;

    @Column(name = "notes", columnDefinition = "text")
    private String notes;

    protected CustomerInteraction() {
    }

    private CustomerInteraction(UUID customerId, InteractionType interactionType,
                                Instant occurredAt, String notes) {
        this.customerId = Objects.requireNonNull(customerId, "customerId");
        apply(interactionType, occurredAt, notes);
    }

    /** @param customerId a customer the caller has already confirmed belongs to their organization */
    public static CustomerInteraction create(UUID customerId, InteractionType interactionType,
                                             Instant occurredAt, String notes) {
        return new CustomerInteraction(customerId, interactionType, occurredAt, notes);
    }

    public void update(InteractionType interactionType, Instant occurredAt, String notes) {
        apply(interactionType, occurredAt, notes);
    }

    private void apply(InteractionType interactionType, Instant occurredAt, String notes) {
        this.interactionType = Objects.requireNonNull(interactionType, "interactionType");
        this.occurredAt = Objects.requireNonNull(occurredAt, "occurredAt");
        this.notes = Text.trimToNull(notes);
    }

    public UUID getCustomerId() {
        return customerId;
    }

    public InteractionType getInteractionType() {
        return interactionType;
    }

    public Instant getOccurredAt() {
        return occurredAt;
    }

    public String getNotes() {
        return notes;
    }
}
