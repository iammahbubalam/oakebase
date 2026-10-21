/**
 * <strong>shared</strong> — value types and dependency-free pure logic, and nothing else.
 *
 * <p>Flat on purpose. There are no aggregates, no services, no endpoints and no tables here, so
 * there is nothing to layer; sub-packages would exist only to resemble the business modules. The
 * two there are pure and stand alone: {@code validation} (annotations) and {@code rule} (the
 * decision-table matcher every engine shares, architecture 04 E4).
 *
 * <p>The defining constraint is the dependency rule the boundary test enforces: <strong>shared
 * depends on nothing.</strong> Not on platform, not on any module. It may reference Jakarta
 * Persistence and Bean Validation annotations — which is what lets {@code Address} be an
 * {@code @Embeddable} and {@code Money} be validated — but it may not reference Spring, and it
 * may not throw {@code DomainException}, because that lives in platform.
 *
 * <p>That last constraint is why the JPA base classes are in {@code platform.api.jpa} rather than
 * here: {@code LifecycleEntity} needs to refuse an operation with an error code, and a value type
 * cannot.
 */
package com.oakebase.shared;
