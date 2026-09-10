package com.oakebase.organization.api.type;

/**
 * What a warehouse is for. Published, because inventory reads it when deciding how stock may move.
 *
 * <p>Deliberately one flat vocabulary rather than a node hierarchy: a supply chain — collection,
 * production, packaging, cold storage, general storage, a branch's own shop floor, goods in
 * transit between any two of them — is all the same {@code warehouse} row, distinguished only by
 * this type and optionally linked to a branch. Adding a stage costs an enum constant; it has never
 * cost a schema change.
 */
public enum WarehouseType {

    /** General storage — including simply piling up large stock with no further processing. */
    MAIN,

    /** Shop floor — stock available to walk-in customers, typically a branch's own warehouse. */
    RETAIL,

    /**
     * Goods in flight between two warehouses. Lets a transfer model real transit time as two
     * movements — out of source into transit, out of transit into destination — without the stock
     * ledger needing an "in transit" concept of its own.
     */
    TRANSIT,

    /** Received but not yet accepted. Matters for perishables and for goods awaiting inspection. */
    QUARANTINE,

    /**
     * Gathers raw material — raw milk from farmers, say — before it enters processing. The
     * upstream-most node in a production supply chain.
     */
    COLLECTION_POINT,

    /**
     * Where raw material becomes finished goods. Only the place is modelled here: a movement can
     * point at this warehouse, but the conversion itself — the bill of materials, raw-in/finished-
     * out — is the Production module, deliberately not built yet. This constant does not smuggle
     * manufacturing in; it just gives a future Production module somewhere to post to.
     */
    PRODUCTION,

    /** Where goods are packed into their sellable pack sizes. */
    PACKAGING,

    /** Refrigerated or otherwise temperature-controlled hold. */
    COLD_STORAGE;

    /** Only a shop floor sells directly to a walk-in customer; every other stage is a stock point. */
    public boolean isSellable() {
        return this == MAIN || this == RETAIL;
    }
}
