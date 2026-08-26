package com.oakebase.platform.api.jpa;

import jakarta.persistence.Column;
import jakarta.persistence.Id;
import jakarta.persistence.MappedSuperclass;
import jakarta.persistence.Version;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;
import org.hibernate.annotations.UuidGenerator;

import java.time.Instant;
import java.util.UUID;

/**
 * Identity, audit columns and optimistic locking — the six fields every persistent aggregate
 * carries and none of them wants to declare.
 *
 * <p>Two rules are enforced here rather than left to each entity:
 *
 * <ul>
 *   <li><strong>UUIDv7 ids.</strong> Time-ordered, so inserts append to the index instead of
 *       scattering across it, and an aggregate holds its identity <em>before</em> it is persisted —
 *       which is what lets it raise a domain event about itself without a flush first.</li>
 *   <li><strong>{@code @Version} on everything.</strong> Rule 7. Inherited, so it cannot be
 *       forgotten on a new aggregate.</li>
 * </ul>
 *
 * <p>{@code createdBy} and {@code updatedBy} stay null until {@code identity} exists and can say
 * who the actor is. They are columns now because adding them later means rewriting every table.
 *
 * <p>This is a persistence concern sitting in a domain class, which strict hexagonal architecture
 * would separate. That trade is deliberate and recorded in spec §3.2: the cost of a parallel
 * persistence model plus mappers, for every aggregate, buys nothing here — Postgres is never
 * being swapped, and Testcontainers makes infrastructure-backed tests fast enough to not need it.
 */
@MappedSuperclass
public abstract class AuditableEntity {

    @Id
    @UuidGenerator(style = UuidGenerator.Style.VERSION_7)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "created_by", updatable = false)
    private UUID createdBy;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Column(name = "updated_by")
    private UUID updatedBy;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    public UUID getId() {
        return id;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public UUID getCreatedBy() {
        return createdBy;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public UUID getUpdatedBy() {
        return updatedBy;
    }

    public long getVersion() {
        return version;
    }

    /**
     * Identity equality on the persistent id, never on business fields: two branches with the same
     * name are not the same branch. An unsaved entity has no id and so equals nothing but itself.
     */
    @Override
    public final boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof AuditableEntity that)) {
            return false;
        }
        // Compare the effective type, not getClass(): a Hibernate proxy is a subclass.
        return id != null
                && id.equals(that.getId())
                && effectiveType(this).equals(effectiveType(that));
    }

    /**
     * Constant by class. An id is null before the first flush and non-null after, so hashing it
     * would move the entity between buckets mid-session and break any Set it had been added to.
     */
    @Override
    public final int hashCode() {
        return effectiveType(this).hashCode();
    }

    private static Class<?> effectiveType(Object entity) {
        Class<?> type = entity.getClass();
        // Hibernate proxies subclass the entity; walk up to the mapped type.
        while (type.getName().contains("$HibernateProxy") || type.getName().contains("$$")) {
            type = type.getSuperclass();
        }
        return type;
    }
}
