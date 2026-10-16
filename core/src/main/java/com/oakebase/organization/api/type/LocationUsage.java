package com.oakebase.organization.api.type;

/**
 * What the system does with a location — the one fixed vocabulary code depends on (core plan 25).
 * Everything a business calls its places (Store, Showroom, Back room…) is a location type instead,
 * and no rule ever branches on that.
 */
public enum LocationUsage {

    /** An ordinary location: it can hold stock, sell or receive according to its capabilities. */
    INTERNAL,

    /**
     * The organization's single system "In transit" location, where stock sits between a transfer's
     * dispatch and its receiving. Created with the organization; never edited, archived, granted
     * on, or named on an ordinary document.
     */
    TRANSIT
}
