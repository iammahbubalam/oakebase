package com.oakebase.organization.internal.domain;

import com.oakebase.organization.api.type.WarehouseType;
import com.oakebase.shared.Code;
import com.oakebase.shared.Text;
import com.oakebase.platform.api.jpa.LifecycleEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import java.util.Objects;
import java.util.UUID;

/**
 * A physical stock location owned by an organization.
 *
 * <p>A sibling of {@link Branch}, not a child of one. A central distribution centre supplies
 * several branches and is nobody's branch warehouse; a branch may keep a small store; stock moves
 * between all of them by transfer. Since the relationship does not exist, there is no
 * {@code branchId} here — not even a nullable one, which would leave every reader asking whether
 * absent meant "central by design" or "not filled in".
 *
 * <p>The grain of the stock ledger: every movement names a warehouse, and every balance is per
 * warehouse. Nothing here knows about quantities — inventory owns those.
 */
@Entity
@Table(name = "warehouse", schema = "organization")
public class Warehouse extends LifecycleEntity {

    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    @Column(name = "name", nullable = false, length = 200)
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(name = "type", nullable = false, length = 20)
    private WarehouseType type;

    /**
     * Per-warehouse override of the default deny. A retail shop floor may legitimately go negative
     * between a sale and the paperwork catching up; a bonded store must never.
     */
    @Column(name = "allow_negative_stock", nullable = false)
    private boolean allowNegativeStock;

    protected Warehouse() {
    }

    private Warehouse(UUID organizationId, Code code, String name,
                      WarehouseType type, boolean allowNegativeStock) {
        super(code);
        this.organizationId = Objects.requireNonNull(organizationId, "organizationId");
        apply(name, type, allowNegativeStock);
    }

    /**
     * @param organizationId an organization the caller has already confirmed exists and is active
     */
    public static Warehouse create(UUID organizationId, Code code, String name,
                                   WarehouseType type, boolean allowNegativeStock) {
        return new Warehouse(organizationId, code, name, type, allowNegativeStock);
    }

    public void update(String name, WarehouseType type, boolean allowNegativeStock) {
        requireActive();
        apply(name, type, allowNegativeStock);
    }

    private void apply(String name, WarehouseType type, boolean allowNegativeStock) {
        this.name = Text.required(name, "name");
        this.type = Objects.requireNonNull(type, "type");
        this.allowNegativeStock = allowNegativeStock;
    }

    public UUID getOrganizationId() {
        return organizationId;
    }

    public String getName() {
        return name;
    }

    public WarehouseType getType() {
        return type;
    }

    public boolean isAllowNegativeStock() {
        return allowNegativeStock;
    }

    @Override
    protected String describe() {
        return "warehouse " + getCode();
    }
}
