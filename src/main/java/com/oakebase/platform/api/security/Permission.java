package com.oakebase.platform.api.security;

/**
 * A capability a caller may hold: {@code INVENTORY.ADJUST}, {@code SALES.CREATE}.
 *
 * <p>Always a capability, never a job title. {@code DELIVERY_MAN_PERMISSION} would tie the
 * authorization engine to an org chart; {@code DELIVERY.COMPLETE} survives the org chart changing,
 * and lets a role nobody has invented yet hold it.
 *
 * <p>An interface rather than one central enum, so a module declares what it can do without
 * {@code identity} importing it — the same shape as {@code ErrorCode}. Each module implements this
 * with a single enum and exposes it through a {@link PermissionCatalog} bean.
 *
 * <p>Codes are part of the API contract: once published, a code never changes meaning. Clients
 * branch on it, and quietly repurposing one breaks them with nothing in any log.
 */
public interface Permission {

    /** {@code MODULE.ACTION}, upper case. For example {@code INVENTORY.ADJUST}. */
    String code();

    /**
     * One sentence, written for the administrator choosing permissions for a role — not for the
     * developer who declared it.
     */
    String description();

    /** The part before the dot. Used to group the permission picker and to validate the code. */
    default String module() {
        String value = code();
        int dot = value.indexOf('.');
        return dot < 0 ? value : value.substring(0, dot);
    }
}
