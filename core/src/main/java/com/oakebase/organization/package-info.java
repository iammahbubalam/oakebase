/**
 * <strong>organization</strong> module — the legal organization, its org units (who is responsible) and its
 * locations (where things physically are): core plan 25, which replaced branch and warehouse. The structural
 * spine every other module scopes to.
 *
 * <p>Three rules shape it. A location's abilities are its <em>capabilities</em>, never its type - code
 * keys on {@code HOLD_STOCK}, {@code SELL}, {@code RECEIVE} and {@code LocationUsage}, not on the business's
 * own words (rule 20). Restructuring needs authority over the <em>container</em> and is audited (rule 21;
 * {@code ContainerPolicy}). And a sub-location is a separately managed area - a back room, a cold room - not
 * a bin or a shelf: moving-average cost is kept per stock-holding location, and bins, when they come, are a
 * warehouse-operations table under a location.
 *
 * <p>Public contract lives in {@code organization.api}. Everything under {@code organization.internal}
 * is module-private: no other module may reference it, and the boundary test enforces that.
 *
 * <p>See {@code docs/core/architecture/02-architecture-specification.md} §5 and {@code docs/core/plans/25-location-and-org-unit-model.md}.
 */
package com.oakebase.organization;
