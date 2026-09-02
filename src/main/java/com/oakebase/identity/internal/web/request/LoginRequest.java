package com.oakebase.identity.internal.web.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * A sign-in request body.
 *
 * <p>Validation here is only shape — present, and within the column. Whether the password is
 * <em>correct</em>, and whether it meets the strength rule, are decided further in: an over-eager
 * check here would answer "too short" to a login and confirm that the real password is longer.
 */
public record LoginRequest(
        @NotBlank @Size(max = 50) String username,
        @NotBlank @Size(max = 200) String password) {
}
