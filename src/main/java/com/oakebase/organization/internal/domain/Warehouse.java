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
 * A physical stock location belonging to exactly one branch.
 *
 * <p>The grain of the stock ledger: every movement names a warehouse, and every balance is per
 * warehouse. Nothing here knows about quantities — inventory owns those.
 */
@Entity
@Table(name = "warehouse", schema = "organization")
public class Warehouse extends LifecycleEntity {

    @Column(name = "branch_id", nullable = false, updatable = false)
    private UUID branchId;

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

    private Warehouse(UUID branchId, Code code, String name,
                      WarehouseType type, boolean allowNegativeStock) {
        super(code);
        this.branchId = Objects.requireNonNull(branchId, "branchId");
        apply(name, type, allowNegativeStock);
    }

    /**
     * @param branchId a branch the caller has already confirmed exists and is active
     */
    public static Warehouse create(UUID branchId, Code code, String name,
                                   WarehouseType type, boolean allowNegativeStock) {
        return new Warehouse(branchId, code, name, type, allowNegativeStock);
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

    public UUID getBranchId() {
        return branchId;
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
