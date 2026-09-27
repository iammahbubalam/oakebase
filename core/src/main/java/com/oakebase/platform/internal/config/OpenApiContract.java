package com.oakebase.platform.internal.config;

import com.oakebase.platform.internal.web.ErrorResponse;
import io.swagger.v3.core.converter.ModelConverters;
import io.swagger.v3.core.converter.ResolvedSchema;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.PathItem;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.parameters.Parameter;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.responses.ApiResponses;
import org.springdoc.core.customizers.GlobalOpenApiCustomizer;
import org.springdoc.core.customizers.GlobalOperationCustomizer;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The parts of the published API contract springdoc cannot infer from a controller (core plan 18,
 * E): stable operation ids, one tag per module, and the error responses every operation can give.
 * A generated client is built from exactly these — function names from the ids, error types from
 * the responses — so they must not depend on a Java method's name or be left out.
 */
@Component
class OpenApiContract implements GlobalOpenApiCustomizer, GlobalOperationCustomizer {

    private static final String ROOT = "com.oakebase.";
    private static final String ERROR_SCHEMA = "ErrorResponse";

    /**
     * What {@code GlobalExceptionHandler} can answer for any request: validation, authentication,
     * authorization, not-found (rule 16 — out of scope reads as absent), conflicts, unprocessable
     * business rules, rate limiting, lock contention (503) and the catch-all. Listed on every
     * operation; an operation that can never produce one of them is over-described, never under.
     */
    private static final Map<String, String> COMMON_ERRORS = ordered(
            "400", "The request was rejected — see details for the fields at fault.",
            "401", "No valid access token.",
            "403", "The caller lacks the permission for this action.",
            "404", "Not found, or outside the caller's scope — the two are indistinguishable.",
            "409", "The request conflicts with the current state.",
            "422", "A business rule refused the request.",
            "429", "Too many requests — see Retry-After.",
            "500", "Unexpected failure; quote the correlationId.",
            "503", "The record is busy; retry shortly.");

    /** The module owning the controller, from its package — the tag a client groups by. */
    @Override
    public Operation customize(Operation operation, HandlerMethod handlerMethod) {
        String name = handlerMethod.getBeanType().getName();
        if (name.startsWith(ROOT)) {
            String module = name.substring(ROOT.length(), name.indexOf('.', ROOT.length()));
            operation.setTags(List.of(module));
        }
        return operation;
    }

    @Override
    public void customise(OpenAPI openApi) {
        registerErrorSchema(openApi);
        if (openApi.getPaths() == null) {
            return;
        }
        openApi.getPaths().forEach((path, item) -> item.readOperationsMap().forEach((method, operation) -> {
            operation.setOperationId(operationId(method, path));
            addErrors(operation);
        }));
    }

    /**
     * {@code POST /api/v1/sales-orders/{id}/confirm} → {@code postSalesOrdersByIdConfirm}. Derived
     * from the route, so renaming a Java method never renames a client function; unique because a
     * method and a path identify one handler. Changes only when the route does — which is a
     * breaking change anyway.
     */
    static String operationId(PathItem.HttpMethod method, String path) {
        StringBuilder id = new StringBuilder(method.name().toLowerCase(Locale.ROOT));
        for (String segment : path.replaceFirst("^/api/v1", "").split("/")) {
            if (segment.isEmpty()) {
                continue;
            }
            if (segment.startsWith("{")) {
                id.append("By").append(capitalize(segment.substring(1, segment.length() - 1)));
            } else {
                Arrays.stream(segment.split("[-_.]")).map(OpenApiContract::capitalize).forEach(id::append);
            }
        }
        return id.toString();
    }

    private static void addErrors(Operation operation) {
        ApiResponses responses = operation.getResponses() == null ? new ApiResponses() : operation.getResponses();
        COMMON_ERRORS.forEach((status, description) -> responses.putIfAbsent(status, error(description)));
        if (hasHeader(operation, "If-Match")) {
            responses.putIfAbsent("412", error("The record changed since it was read — fetch it and reapply."));
        }
        if (requiresHeader(operation, "If-Match")) {
            responses.putIfAbsent("428", error("If-Match is required on this update."));
        }
        if (requiresHeader(operation, "Idempotency-Key")) {
            responses.putIfAbsent("428", error("Idempotency-Key is required on this command."));
        }
        operation.setResponses(sorted(responses));
    }

    private static ApiResponse error(String description) {
        return new ApiResponse().description(description).content(new Content().addMediaType(
                "application/json",
                new MediaType().schema(new Schema<>().$ref("#/components/schemas/" + ERROR_SCHEMA))));
    }

    /** {@code ErrorResponse} is never a handler's return type, so springdoc never meets it. */
    private static void registerErrorSchema(OpenAPI openApi) {
        ResolvedSchema resolved = ModelConverters.getInstance(true).resolveAsResolvedSchema(
                new io.swagger.v3.core.converter.AnnotatedType(ErrorResponse.class));
        resolved.referencedSchemas.forEach(openApi.getComponents()::addSchemas);
    }

    private static boolean hasHeader(Operation operation, String header) {
        return header(operation, header) != null;
    }

    private static boolean requiresHeader(Operation operation, String header) {
        Parameter parameter = header(operation, header);
        return parameter != null && Boolean.TRUE.equals(parameter.getRequired());
    }

    private static Parameter header(Operation operation, String header) {
        if (operation.getParameters() == null) {
            return null;
        }
        return operation.getParameters().stream()
                .filter(p -> "header".equals(p.getIn()) && header.equalsIgnoreCase(p.getName()))
                .findFirst().orElse(null);
    }

    private static ApiResponses sorted(ApiResponses responses) {
        ApiResponses ordered = new ApiResponses();
        responses.entrySet().stream().sorted(Map.Entry.comparingByKey())
                .forEach(e -> ordered.addApiResponse(e.getKey(), e.getValue()));
        return ordered;
    }

    private static String capitalize(String s) {
        return s.isEmpty() ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    private static Map<String, String> ordered(String... pairs) {
        Map<String, String> map = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) {
            map.put(pairs[i], pairs[i + 1]);
        }
        return map;
    }
}
