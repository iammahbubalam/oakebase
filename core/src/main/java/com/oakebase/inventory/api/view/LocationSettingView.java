package com.oakebase.inventory.api.view;

import java.util.UUID;

/**
 * What inventory decides for one location (core plan 25). A location nobody ever configured reads as the
 * defaults at {@code version} 0 - there is no "not found" for a setting.
 *
 * @param version 0 for the defaults; 1 once the first setting was saved, then one more per change - the ETag a
 *                client sends back as {@code If-Match}
 */
public record LocationSettingView(UUID locationId, boolean allowNegativeStock, long version) {
}
