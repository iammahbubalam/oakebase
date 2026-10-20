/**
 * <strong>platform</strong> — cross-cutting mechanics every module relies on and none should own.
 *
 * <p>Deliberately shaped differently from a business module. There are no aggregates here, no
 * transaction boundary and no endpoints of its own, so the {@code domain / service / web} layering
 * would be empty ceremony. What holds instead is the same underlying rule: one package, one kind
 * of thing.
 *
 * <pre>
 * api/error   the error contract — Problem, ErrorCode, DomainException, CommonError
 * api/jpa     persistence support every entity inherits — AuditableEntity, LifecycleEntity
 * api/web     helpers module controllers use — ETag
 * api/settings  what a business can configure — SettingDefinition, SettingsCatalog, the read API Settings (core plan 42)
 * internal/   the implementations. Grouped by mechanism, not by layer, because outbox,
 *             idempotency, audit and sequences are independent of each other.
 * </pre>
 *
 * <p>The distinction against {@code shared}: shared holds <em>values</em> and depends on nothing;
 * platform holds <em>mechanisms</em> and may depend on shared. That is why the JPA base classes
 * live here — {@code LifecycleEntity} throws {@code DomainException}, and a value type may not.
 */
package com.oakebase.platform;
