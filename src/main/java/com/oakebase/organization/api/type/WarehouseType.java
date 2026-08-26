package com.oakebase.organization.api.type;

/**
 * What a warehouse is for. Published, because inventory reads it when deciding how stock may move.
 */
public enum WarehouseType {

    /** General storage. */
    MAIN,

    /** Shop floor — stock available to walk-in customers. */
    RETAIL,

    /**
     * Goods in flight between two warehouses. Lets a transfer model real transit time as two
     * movements — out of source into transit, out of transit into destination — without the stock
     * ledger needing an "in transit" concept of its own.
     */
    TRANSIT,

    /** Received but not yet accepted. Matters for perishables and for goods awaiting inspection. */
    QUARANTINE;

    /** Transit stock is owned but not sellable; it is in a lorry. */
    public boolean isSellable() {
        return this == MAIN || this == RETAIL;
    }
}
