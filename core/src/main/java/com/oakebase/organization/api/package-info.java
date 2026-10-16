/**
 * The published contract of the <strong>organization</strong> module — everything another module
 * may reference, and nothing else. The boundary test fails the build on any import of
 * {@code organization.internal}.
 *
 * <p>Split by kind, so the shape is identical in every module and stays readable as it grows:
 *
 * <ul>
 *   <li>{@code query} — the operations another module may call. Read-only by design: a module
 *       that needs an organization <em>changed</em> has a design problem, not a missing method.</li>
 *   <li>{@code view}  — the records those operations return. Never entities, which would hand
 *       callers setters, lazy proxies and a version they might act on.</li>
 *   <li>{@code type}  — published vocabulary. Enums that appear in views and in requests.</li>
 * </ul>
 *
 * <p>A fourth, {@code event}, appears in modules that publish domain events. Organization does
 * not; nothing downstream reacts to a location being renamed.
 */
package com.oakebase.organization.api;
