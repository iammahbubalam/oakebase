package com.oakebase.accounting.api.type;

/**
 * Whether a fiscal year or one of its periods still accepts postings. {@code CLOSED} is not
 * terminal — {@code reopen} is a permissioned, audited action (spec §9.4).
 */
public enum FiscalStatus {
    OPEN,
    CLOSED
}
