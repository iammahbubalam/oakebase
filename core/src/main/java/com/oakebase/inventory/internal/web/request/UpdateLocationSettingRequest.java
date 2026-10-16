package com.oakebase.inventory.internal.web.request;

import jakarta.validation.constraints.NotNull;

/**
 * @param allowNegativeStock whether an issue may drive the location's on-hand below zero (default and safe
 *                           answer: no). Stated explicitly on every save - a full replacement, like every PUT.
 */
public record UpdateLocationSettingRequest(@NotNull Boolean allowNegativeStock) {
}
