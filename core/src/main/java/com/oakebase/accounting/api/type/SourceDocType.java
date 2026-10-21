package com.oakebase.accounting.api.type;

/**
 * The {@code sourceDocType} values accounting itself reads back — to refuse a generic reversal of
 * a document-owned entry, to build customer and supplier statements — as opposed to any other label
 * a caller may post under. The posting module and accounting both name the value through this
 * class, so renaming one side is a compile error rather than a guard that silently stops matching
 * (definition-of-done-auditor, seventh pass: the reversal denylist and the statement SQL each held
 * their own copy of every string).
 *
 * <p>Strings, not an enum: {@code JournalCommand.sourceDocType} stays an open {@code String} —
 * manual and opening-balance entries post under values nobody else interprets.
 */
public final class SourceDocType {

    /** {@code sales.Delivery}: Dr COGS / Cr Inventory. */
    public static final String DELIVERY = "DELIVERY";
    /** {@code sales.SalesInvoice}: Dr AR / Cr Revenue. */
    public static final String SALES_INVOICE = "SALES_INVOICE";
    /** {@code sales.CustomerReceipt}: Dr Cash-or-Bank / Cr AR. */
    public static final String RECEIPT = "RECEIPT";
    /** {@code purchasing.GoodsReceipt}: Dr Inventory / Cr GRNI. */
    public static final String GRN = "GRN";
    /** {@code purchasing.SupplierInvoice}: Dr GRNI (and VAT Input) / Cr AP. */
    public static final String SUPPLIER_INVOICE = "SUPPLIER_INVOICE";
    /** {@code purchasing.DirectPurchase}: Dr Inventory / Cr AP. */
    public static final String DIRECT_PURCHASE = "DIRECT_PURCHASE";
    /** {@code purchasing.SupplierPayment}: Dr AP / Cr Cash-or-Bank. */
    public static final String PAYMENT = "PAYMENT";
    /** {@code inventory} adjustment: Dr Inventory / Cr Opening Balance Equity or Inventory Gain, or Dr Inventory Loss / Cr Inventory. */
    public static final String STOCK_ADJUSTMENT = "STOCK_ADJUSTMENT";
    /** {@code inventory} in-transit write-off (a transfer received short): Dr Inventory Loss / Cr Inventory. */
    public static final String TRANSIT_LOSS = "TRANSIT_LOSS";
    /** An accountant's manual opening-balance entry. Describes the past by nature - exempt from the back-dating window (plan 27). */
    public static final String OPENING_BALANCE = "OPENING_BALANCE";
    /** {@code inventory} opening stock: Dr Inventory / Cr Opening Balance Equity. Exempt from the back-dating window (plan 27). */
    public static final String OPENING_STOCK = "OPENING_STOCK";
    /** A reversing mirror posted by {@code PostingService.reverse}. */
    public static final String REVERSAL = "REVERSAL";

    private SourceDocType() {
    }

    /**
     * The documents that move stock, and so are the only ones that may post to the inventory account (core plan 43, X0):
     * a posting to inventory with no stock movement behind it makes stock value disagree with the ledger (test 10). A
     * reversal mirrors an entry that already passed this rule and does not come through here.
     */
    public static boolean movesStock(String sourceDocType) {
        return DELIVERY.equals(sourceDocType) || GRN.equals(sourceDocType) || DIRECT_PURCHASE.equals(sourceDocType)
                || STOCK_ADJUSTMENT.equals(sourceDocType) || TRANSIT_LOSS.equals(sourceDocType)
                || OPENING_STOCK.equals(sourceDocType);
    }

    /** Facts that describe the past by nature, so the back-dating window does not apply to them (the future limit always does). */
    public static boolean isHistorical(String sourceDocType) {
        return OPENING_BALANCE.equals(sourceDocType) || OPENING_STOCK.equals(sourceDocType);
    }
}
