package com.oakebase.platform;

import com.oakebase.support.AbstractIntegrationTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * What the API answers when the request is wrong before any business rule is reached.
 *
 * <p>This surface had no test, and it was broken in a way nothing would have noticed from inside:
 * every one of the cases below returned <strong>500</strong> with an ERROR-level stack trace,
 * because {@code @ExceptionHandler(Exception.class)} outranks Spring's own handling of the
 * status-carrying exceptions it raises before a controller is entered. Since
 * {@code /api/v1/auth/**} is {@code permitAll}, that made {@code GET /api/v1/auth/login} a way for
 * an anonymous caller to write stack traces into the log at will — and a 500 tells a well-behaved
 * client to retry a request that can never succeed.
 *
 * <p>Every assertion here names a status the framework already knew. The bug was never that the
 * status was unknown; it was that our own catch-all discarded it.
 */
@AutoConfigureMockMvc
@DisplayName("error surface")
class ErrorSurfaceIT extends AbstractIntegrationTest {

    @Autowired
    private MockMvc mvc;

    // ---------------------------------------------------------------- protocol

    @Test
    @DisplayName("a wrong method is 405 and says which methods are allowed")
    void wrongMethodIsMethodNotAllowed() throws Exception {
        mvc.perform(get("/api/v1/auth/login"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(header().string(HttpHeaders.ALLOW, "POST"))
                .andExpect(jsonPath("$.code").value("COMMON.METHOD_NOT_ALLOWED"))
                .andExpect(jsonPath("$.correlationId").isNotEmpty());
    }

    @Test
    @DisplayName("another wrong method on the same path is also 405")
    void deleteIsAlsoMethodNotAllowed() throws Exception {
        mvc.perform(delete("/api/v1/auth/login"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.code").value("COMMON.METHOD_NOT_ALLOWED"));
    }

    @Test
    @DisplayName("a body in a media type we do not read is 415, not 500")
    void wrongContentTypeIsUnsupportedMediaType() throws Exception {
        mvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.TEXT_PLAIN)
                        .content("not json"))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.code").value("COMMON.UNSUPPORTED_MEDIA_TYPE"));
    }

    @Test
    @DisplayName("malformed JSON is 400 and never quotes the parser")
    void malformedJsonIsBadRequest() throws Exception {
        mvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\": "))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COMMON.VALIDATION_FAILED"))
                // The parser's message names the offending byte offset and the class it was
                // building. Neither belongs in a response.
                .andExpect(content().string(org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.containsString("LoginRequest"))));
    }

    // ---------------------------------------------------------------- authentication

    @Test
    @DisplayName("an absent credential is 401 carrying the error shape, not an empty body")
    void missingCredentialCarriesABody() throws Exception {
        mvc.perform(get("/api/v1/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("COMMON.UNAUTHENTICATED"))
                .andExpect(jsonPath("$.correlationId").isNotEmpty())
                .andExpect(jsonPath("$.timestamp").isNotEmpty())
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, "Bearer realm=\"oakebase\""))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"));
    }

    @Test
    @DisplayName("a forged credential is 401 carrying the error shape")
    void forgedCredentialCarriesABody() throws Exception {
        mvc.perform(get("/api/v1/me").header(HttpHeaders.AUTHORIZATION, "Bearer not-a-token"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("COMMON.UNAUTHENTICATED"));
    }

    @Test
    @DisplayName("the 401 never says whether the path exists")
    void unknownPathIsIndistinguishableFromAKnownOne() throws Exception {
        // Both unauthenticated, both 401, same code. A 404 here would let an anonymous caller
        // map the API surface before holding any credential.
        mvc.perform(get("/api/v1/no-such-endpoint"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("COMMON.UNAUTHENTICATED"));
    }

    // ---------------------------------------------------------------- what stays open

    @Test
    @DisplayName("health stays reachable without a credential")
    void healthIsOpen() throws Exception {
        mvc.perform(get("/actuator/health")).andExpect(status().isOk());
    }

    @Test
    @DisplayName("the public key set stays reachable without a credential")
    void jwksIsOpen() throws Exception {
        mvc.perform(get("/.well-known/jwks.json"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.keys[0].kty").value("RSA"))
                // The private half must never appear. 'd' is the RSA private exponent; if it is
                // ever present here, every token this system has ever signed is forgeable.
                .andExpect(jsonPath("$.keys[0].d").doesNotExist())
                .andExpect(jsonPath("$.keys[0].p").doesNotExist());
    }
}
