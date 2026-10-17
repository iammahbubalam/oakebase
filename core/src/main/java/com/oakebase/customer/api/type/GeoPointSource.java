package com.oakebase.customer.api.type;

/**
 * How a customer address's map point was captured (core plan 31). It says how much to trust the point, not where
 * it is: a point taken from a phone carries the accuracy the phone reported; a typed or pasted one is only as good
 * as the person.
 */
public enum GeoPointSource {

    /** Typed in, latitude and longitude. */
    MANUAL,

    /** The phone's own location at the moment of a button press (carries the reported accuracy). */
    DEVICE,

    /** Picked on a map. */
    MAP,

    /** Read out of a pasted maps link. */
    LINK
}
