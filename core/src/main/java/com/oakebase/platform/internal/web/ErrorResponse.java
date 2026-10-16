package com.oakebase.platform.internal.web;

import io.swagger.v3.oas.annotations.media.Schema;
import org.jspecify.annotations.Nullable;
import com.fasterxml.jackson.annotation.JsonInclude;

import java.time.Instant;
import java.util.List;

/**
 * The one error shape every failure produces.
 *
 * <p>{@code server.error.include-message: never} is set, so without this every failure would be an
 * opaque 500 with no code and no way for a client to react.
 *
 * <pre>{@code
 * {
 *   "code": "LOCATION.CODE_TAKEN",
 *   "message": "location code DHK is already used in this organization",
 *   "correlationId": "01931a...",
 *   "timestamp": "2026-08-27T10:15:30Z",
 *   "details": [ { "field": "code", "issue": "DHK" } ]
 * }
 * }</pre>
 *
 * <p>{@code code} is the contract; {@code message} is for a human reading a log. Clients branch on
 * the code and never parse the message.
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ErrorResponse(
        String code,
        String message,
        String correlationId,
        Instant timestamp,
        List<Detail> details) {

    /** One field-level problem. {@code field} is absent for errors that are not about a field. */
    @Schema(name = "ErrorDetail")
    public record Detail(@Nullable String field, String issue) {
    }
}
