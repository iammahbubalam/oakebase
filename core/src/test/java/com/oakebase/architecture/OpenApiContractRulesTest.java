package com.oakebase.architecture;

import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.domain.JavaMethod;
import com.tngtech.archunit.core.domain.JavaMethodCall;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import io.swagger.v3.oas.annotations.Parameter;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Keeps the OpenAPI spec from drifting away from what the controllers do (core plan 18, E2 and E4).
 *
 * <p>Springdoc documents a response code from {@code @ResponseStatus} and a header as required from
 * {@code @Parameter(required = true)}; the runtime behaviour comes from the method body —
 * {@code ResponseEntity.created(...)}, {@code ETag.require(...)}, {@code IdempotencyKey.require(...)}.
 * Nothing ties the two together except these rules: each reads the calls from bytecode and fails
 * when the annotation that describes them is missing, or claims a call that is not there.
 *
 * <p>Not covered here: the idempotent document writes, whose status is a literal passed to
 * {@code IdempotencyGuard.execute} inside the service. {@code OpenApiContractIT} holds that table.
 */
@DisplayName("OpenAPI contract rules")
class OpenApiContractRulesTest {

    private static final JavaClasses CLASSES = new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
            .importPackages("com.oakebase");

    private static final String ETAG = "com.oakebase.platform.api.web.ETag";
    private static final String IDEMPOTENCY_KEY = "com.oakebase.platform.api.web.IdempotencyKey";

    @Test
    @DisplayName("no two request or response records share a simple name — the OpenAPI document keys schemas by it, "
            + "and a nested Line next to another nested Line silently becomes one schema")
    void schemaNamesAreUnique() {
        Map<String, List<String>> bySimpleName = new java.util.TreeMap<>();
        CLASSES.stream()
                .filter(c -> c.isRecord() && (c.getPackageName().contains(".web.request")
                        || c.getPackageName().contains(".web.view") || c.getPackageName().contains(".web.response")
                        || c.getPackageName().endsWith(".api.view")))
                .forEach(c -> bySimpleName.computeIfAbsent(c.getSimpleName(), _ -> new ArrayList<>()).add(c.getName()));
        assertThat(bySimpleName).as("records found").hasSizeGreaterThan(150);
        Map<String, List<String>> clashes = bySimpleName.entrySet().stream()
                .filter(e -> e.getValue().size() > 1)
                .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
        assertThat(clashes).as("rename one of each pair (e.g. DispatchLineItemRequest, not a nested Line)").isEmpty();
    }

    @Test
    @DisplayName("a request record's helper methods are @JsonIgnore'd — else they become properties the server refuses (F-007)")
    void requestHelpersAreNotProperties() {
        List<String> wrong = new ArrayList<>();
        long requests = CLASSES.stream()
                .filter(c -> c.getPackageName().contains(".web.request") && c.isRecord()).count();
        assertThat(requests).as("request records found").isGreaterThan(40);
        CLASSES.stream().filter(c -> c.getPackageName().contains(".web.request") && c.isRecord()).forEach(request -> {
            Set<String> components = Stream.of(request.reflect().getRecordComponents())
                    .map(java.lang.reflect.RecordComponent::getName).collect(Collectors.toSet());
            Stream.of(request.reflect().getDeclaredMethods())
                    .filter(m -> java.lang.reflect.Modifier.isPublic(m.getModifiers())
                            && !java.lang.reflect.Modifier.isStatic(m.getModifiers())
                            && m.getParameterCount() == 0 && !m.isSynthetic()
                            && (m.getName().startsWith("is") || m.getName().startsWith("get"))
                            && !components.contains(m.getName())
                            && !m.isAnnotationPresent(com.fasterxml.jackson.annotation.JsonIgnore.class))
                    .forEach(m -> wrong.add(request.getName() + "." + m.getName() + "()"));
        });
        assertThat(wrong).as("add @JsonIgnore: Jackson reads isX()/getX() as a property").isEmpty();
    }

    @Test
    @DisplayName("a handler that answers created() or noContent() documents 201 or 204")
    void successStatusesAreDocumented() {
        // A filter that matched nothing would pass every rule here forever.
        assertThat(handlers().count()).as("request-mapped controller methods found").isGreaterThan(150);
        List<String> wrong = new ArrayList<>();
        handlers().forEach(handler -> {
            HttpStatus documented = documentedStatus(handler);
            if (calls(handler, "org.springframework.http.ResponseEntity", "created")
                    && documented != HttpStatus.CREATED) {
                wrong.add(describe(handler) + " calls ResponseEntity.created but documents " + documented);
            }
            if (calls(handler, "org.springframework.http.ResponseEntity", "noContent")
                    && documented != HttpStatus.NO_CONTENT) {
                wrong.add(describe(handler) + " calls ResponseEntity.noContent but documents " + documented);
            }
        });
        assertThat(wrong).as("add @ResponseStatus with the status the method really returns").isEmpty();
    }

    @Test
    @DisplayName("If-Match is documented as required exactly where ETag.require enforces it")
    void ifMatchRequiredMatchesETagRequire() {
        assertThat(headerMismatches(HttpHeaders.IF_MATCH, ETAG)).isEmpty();
    }

    @Test
    @DisplayName("Idempotency-Key is documented as required exactly where IdempotencyKey.require enforces it")
    void idempotencyKeyRequiredMatchesRequire() {
        assertThat(headerMismatches("Idempotency-Key", IDEMPOTENCY_KEY)).isEmpty();
    }

    /**
     * Both directions: a method that enforces the header must document it as required, and one
     * that documents it as required must enforce it — {@code @RequestHeader(required = false)} stays
     * on both, so the enforcement's 428 is not replaced by Spring's generic 400.
     */
    private static List<String> headerMismatches(String header, String enforcer) {
        List<String> wrong = new ArrayList<>();
        handlers().forEach(handler -> {
            boolean enforced = calls(handler, enforcer, "require");
            Boolean documented = headerDocumentedRequired(handler, header);
            if (enforced && !Boolean.TRUE.equals(documented)) {
                wrong.add(describe(handler) + " enforces " + header + " but does not document it as required");
            }
            if (!enforced && Boolean.TRUE.equals(documented)) {
                wrong.add(describe(handler) + " documents " + header + " as required but never enforces it");
            }
        });
        return wrong;
    }

    /** {@code null} when the handler takes no such header at all. */
    private static Boolean headerDocumentedRequired(JavaMethod handler, String header) {
        Method method = handler.reflect() instanceof Method m ? m : null;
        if (method == null) {
            return null;
        }
        for (java.lang.reflect.Parameter parameter : method.getParameters()) {
            RequestHeader requestHeader = parameter.getAnnotation(RequestHeader.class);
            if (requestHeader == null) {
                continue;
            }
            String name = requestHeader.value().isEmpty() ? requestHeader.name() : requestHeader.value();
            if (name.equalsIgnoreCase(header)) {
                Parameter documented = parameter.getAnnotation(Parameter.class);
                return documented != null && documented.required();
            }
        }
        return null;
    }

    private static HttpStatus documentedStatus(JavaMethod handler) {
        return handler.isAnnotatedWith(ResponseStatus.class)
                ? handler.getAnnotationOfType(ResponseStatus.class).value()
                : HttpStatus.OK;
    }

    private static Stream<JavaMethod> handlers() {
        return CLASSES.stream()
                .filter(c -> c.isAnnotatedWith(RestController.class))
                .flatMap(c -> c.getMethods().stream())
                .filter(m -> !m.getName().startsWith("lambda$"))
                .filter(m -> m.getAnnotations().stream().anyMatch(a -> a.getRawType().getName()
                        .startsWith("org.springframework.web.bind.annotation.")
                        && a.getRawType().getSimpleName().endsWith("Mapping")));
    }

    /** Calls from the method itself and from the lambdas it declares (compiled as separate methods). */
    private static boolean calls(JavaMethod method, String owner, String name) {
        JavaClass declaring = method.getOwner();
        Set<JavaMethodCall> all = Stream.concat(
                        method.getMethodCallsFromSelf().stream(),
                        declaring.getMethods().stream()
                                .filter(m -> m.getName().startsWith("lambda$" + method.getName() + "$"))
                                .flatMap(m -> m.getMethodCallsFromSelf().stream()))
                .collect(Collectors.toSet());
        return all.stream().anyMatch(call -> call.getTargetOwner().getName().equals(owner)
                && call.getName().equals(name));
    }

    private static String describe(JavaMethod method) {
        return method.getOwner().getSimpleName() + "." + method.getName();
    }
}
