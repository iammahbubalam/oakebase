package com.oakebase.identity.internal.web.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * @param password only the outer bounds are checked here. The real rule — minimum length, and the
 *                 72-byte ceiling BCrypt silently truncates at — lives with the hasher, so every
 *                 path that sets a password gets it rather than only this one.
 */
public record CreateUserRequest(
        @NotBlank @Size(min = 3, max = 50) String username,
        @NotBlank @Size(max = 200) String password,
        @NotBlank @Size(max = 200) String displayName) {
}
