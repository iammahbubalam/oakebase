package com.oakebase.identity.internal.web.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * A refresh or logout body.
 *
 * <p>The token travels in the body rather than in a header or a cookie: a header lands in access
 * logs and proxy traces, and a cookie would make this endpoint subject to CSRF, which the stateless
 * bearer design otherwise avoids entirely.
 */
public record RefreshRequest(@NotBlank @Size(max = 200) String refreshToken) {
}
