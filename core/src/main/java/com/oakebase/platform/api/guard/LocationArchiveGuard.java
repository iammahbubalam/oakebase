package com.oakebase.platform.api.guard;

import java.util.List;
import java.util.UUID;

/**
 * Asks a module whether anything of its own still depends on a location, before the location is archived
 * (core plan 25).
 *
 * <p>The question is {@code organization}'s - it owns locations and the archive command - but the answer is
 * not: whether stock still sits somewhere is {@code inventory}'s, whether orders are still open is
 * {@code sales}'. {@code organization} may not import them (they depend on it), so the contract lives here, in
 * {@code platform}, and each module that holds something that can strand a location implements it. This is the
 * same inverted shape as {@link com.oakebase.platform.api.security.ScopeHierarchy}: contract in
 * {@code platform}, answer in the module that knows, collected by the module that asks.
 *
 * <p>An implementation is a read: it runs inside the archiving transaction, authorizes nothing and writes
 * nothing. It must be cheap and must not throw for an unknown id - "nothing here depends on it" is a valid answer.
 */
public interface LocationArchiveGuard {

    /**
     * What of this module's still depends on the location, one short sentence each, written for the person
     * trying to archive it ("3 products still hold stock here"). Empty when nothing does.
     */
    List<String> blockersOf(UUID locationId);
}
