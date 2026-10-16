package com.oakebase.platform;

import com.oakebase.support.AbstractIntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiConsumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/**
 * The published OpenAPI document says what a generated client needs (core plan 18, E): stable ids
 * and tags, which fields are present and which may be null, the real success status, the error
 * body, and the headers the server insists on. {@code OpenApiTruthIT} checks the nullability claims
 * against real responses; this class checks the document itself.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@DisplayName("OpenAPI contract")
class OpenApiContractIT extends AbstractIntegrationTest {

    private static final Set<String> MODULES = Set.of("platform", "identity", "organization", "catalog",
            "supplier", "customer", "inventory", "accounting", "purchasing", "sales");

    /**
     * The 25 idempotent document writes pass their status as a literal into
     * {@code IdempotencyGuard.execute} inside the service, where no bytecode rule can see it — so
     * the documented status is pinned here, one row per operation, against those literals.
     */
    private static final Map<String, String> IDEMPOTENT_WRITES = Map.ofEntries(
            Map.entry("post /api/v1/customer-prices", "201"),
            Map.entry("post /api/v1/customer-receipts", "201"),
            Map.entry("post /api/v1/deliveries", "201"),
            Map.entry("post /api/v1/deliveries/{id}/reverse", "201"),
            Map.entry("post /api/v1/direct-purchases", "201"),
            Map.entry("post /api/v1/goods-receipts", "201"),
            Map.entry("post /api/v1/goods-receipts/{id}/reverse", "201"),
            Map.entry("post /api/v1/inventory/adjustments", "201"),
            Map.entry("post /api/v1/inventory/transfers", "201"),
            Map.entry("post /api/v1/stock-transfers", "201"),
            Map.entry("post /api/v1/stock-transfers/{id}/cancel", "200"),
            Map.entry("post /api/v1/stock-transfers/{id}/dispatch", "200"),
            Map.entry("post /api/v1/stock-transfers/{id}/receive", "200"),
            Map.entry("post /api/v1/stock-transfers/{id}/reject", "200"),
            Map.entry("post /api/v1/journal-entries", "201"),
            Map.entry("post /api/v1/journal-entries/{id}/reverse", "201"),
            Map.entry("post /api/v1/purchase-orders", "201"),
            Map.entry("post /api/v1/purchase-orders/{id}/approve", "200"),
            Map.entry("post /api/v1/purchase-orders/{id}/cancel", "200"),
            Map.entry("post /api/v1/purchase-orders/{id}/close", "200"),
            Map.entry("post /api/v1/recurring-order-templates/due/drafts", "200"),
            Map.entry("post /api/v1/sales-invoices", "201"),
            Map.entry("post /api/v1/sales-orders", "201"),
            Map.entry("post /api/v1/sales-orders/quick-sale", "201"),
            Map.entry("post /api/v1/sales-orders/{id}/cancel", "200"),
            Map.entry("post /api/v1/sales-orders/{id}/close", "200"),
            Map.entry("post /api/v1/sales-orders/{id}/confirm", "200"),
            Map.entry("put /api/v1/sales-orders/{id}/lines/{lineId}/price", "200"),
            Map.entry("post /api/v1/supplier-invoices", "201"),
            Map.entry("post /api/v1/supplier-payments", "201"));

    @Autowired
    private MockMvc mvc;
    @Autowired
    private ObjectMapper json;

    private JsonNode spec;

    @BeforeEach
    void load() throws Exception {
        MvcResult result = mvc.perform(get("/v3/api-docs")).andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        spec = json.readTree(result.getResponse().getContentAsString());
    }

    private void eachOperation(BiConsumer<String, JsonNode> check) {
        spec.get("paths").properties().forEach(path -> path.getValue().properties().forEach(op -> {
            if (op.getValue().has("responses")) {
                check.accept(op.getKey() + " " + path.getKey(), op.getValue());
            }
        }));
    }

    private JsonNode schema(String name) {
        return spec.get("components").get("schemas").get(name);
    }

    private static Set<String> texts(JsonNode array) {
        Set<String> out = new HashSet<>();
        if (array != null) {
            array.forEach(node -> out.add(node.stringValue()));
        }
        return out;
    }

    /** OpenAPI 3.1 writes one type as a string and several as an array. */
    private static Set<String> types(JsonNode property) {
        JsonNode type = property.get("type");
        return type != null && type.isString() ? Set.of(type.stringValue()) : texts(type);
    }

    private static boolean allowsNull(JsonNode property) {
        JsonNode type = property.get("type");
        if (type != null && type.isArray() && texts(type).contains("null")) {
            return true;
        }
        JsonNode anyOf = property.get("anyOf");
        if (anyOf != null) {
            for (JsonNode option : anyOf) {
                if (option.has("type") && "null".equals(option.get("type").stringValue())) {
                    return true;
                }
            }
        }
        return false;
    }

    @Test
    @DisplayName("is OpenAPI 3.1, and the .yaml form is public too")
    void versionAndYaml() throws Exception {
        assertThat(spec.get("openapi").stringValue()).startsWith("3.1");
        assertThat(mvc.perform(get("/v3/api-docs.yaml")).andReturn().getResponse().getStatus()).isEqualTo(200);
    }

    @Test
    @DisplayName("every operation has a unique operationId and exactly one module tag")
    void idsAndTags() {
        List<String> ids = new ArrayList<>();
        List<String> wrong = new ArrayList<>();
        eachOperation((name, op) -> {
            ids.add(op.path("operationId").stringValue());
            Set<String> tags = texts(op.get("tags"));
            if (tags.size() != 1 || !MODULES.containsAll(tags)) {
                wrong.add(name + " tags " + tags);
            }
        });
        assertThat(ids).hasSizeGreaterThan(150).doesNotContainNull().doesNotHaveDuplicates();
        assertThat(wrong).isEmpty();
        assertThat(spec.at("/paths/~1api~1v1~1sales-orders~1{id}~1confirm/post/operationId").stringValue())
                .isEqualTo("postSalesOrdersByIdConfirm");
    }

    @Test
    @DisplayName("a response record lists every field as required, and only @Nullable ones allow null")
    void nullability() {
        JsonNode product = schema("ProductView");
        assertThat(texts(product.get("required"))).contains("id", "organizationId", "code", "name", "status",
                "version", "brand");
        assertThat(allowsNull(product.at("/properties/brand"))).isTrue();
        assertThat(allowsNull(product.at("/properties/categoryId"))).isTrue();
        assertThat(allowsNull(product.at("/properties/id"))).isFalse();
        assertThat(allowsNull(product.at("/properties/name"))).isFalse();

        JsonNode page = schema("CursorPageProductView");
        assertThat(texts(page.get("required"))).containsExactlyInAnyOrder("items", "nextCursor");
        assertThat(allowsNull(page.at("/properties/nextCursor"))).isTrue();
        assertThat(allowsNull(page.at("/properties/items"))).isFalse();

        // A nullable reference to another schema: anyOf [$ref, null].
        JsonNode receipt = schema("QuickSaleResponse").at("/properties/receipt");
        assertThat(allowsNull(receipt)).isTrue();
        assertThat(receipt.at("/anyOf/0/$ref").stringValue()).endsWith("/CustomerReceiptResponse");
    }

    @Test
    @DisplayName("money and quantities are decimal strings, and no schema anywhere is a JSON number")
    void decimalsAreStrings() {
        JsonNode line = schema("SalesOrderLineResponse");
        JsonNode ordered = line.at("/properties/orderedQuantity");
        assertThat(types(ordered)).containsExactly("string");
        assertThat(ordered.get("format").stringValue()).isEqualTo("decimal");
        assertThat(ordered.get("pattern").stringValue()).isEqualTo("^-?[0-9]+(\\.[0-9]+)?$");
        // Nullable keeps the decimal shape and adds null.
        JsonNode price = line.at("/properties/unitPrice");
        assertThat(types(price)).containsExactlyInAnyOrder("string", "null");
        assertThat(price.get("format").stringValue()).isEqualTo("decimal");

        List<String> numbers = new ArrayList<>();
        spec.at("/components/schemas").properties().forEach(model -> {
            JsonNode properties = model.getValue().get("properties");
            if (properties != null) {
                properties.properties().forEach(property -> {
                    if (property.getValue().toString().contains("\"number\"")) {
                        numbers.add(model.getKey() + "." + property.getKey());
                    }
                });
            }
        });
        assertThat(numbers).as("a JSON number is a float in every browser").isEmpty();
    }

    @Test
    @DisplayName("address requests publish isDefault only — the isDefaultOrFalse helper is not a property (F-007)")
    void addressRequestsHaveNoHelperProperty() {
        for (String name : List.of("CreateCustomerAddressRequest", "UpdateCustomerAddressRequest",
                "CreateSupplierAddressRequest", "UpdateSupplierAddressRequest")) {
            Set<String> properties = texts(fieldNames(schema(name).get("properties")));
            assertThat(properties).as(name).contains("isDefault").doesNotContain("defaultOrFalse");
        }
    }

    @Test
    @DisplayName("request bodies keep Bean Validation's required list, not every field")
    void requestBodiesAreNotAllRequired() {
        Set<String> required = texts(schema("CreateCategoryRequest").get("required"));
        assertThat(required).contains("organizationId", "code", "name").doesNotContain("description");
    }

    @Test
    @DisplayName("creates document 201, empty answers 204, idempotent writes their real status")
    void successStatuses() {
        assertThat(texts(fieldNames(spec.at("/paths/~1api~1v1~1categories/post/responses"))))
                .contains("201").doesNotContain("200");
        assertThat(texts(fieldNames(spec.at("/paths/~1api~1v1~1auth~1logout/post/responses"))))
                .contains("204").doesNotContain("200");

        List<String> wrong = new ArrayList<>();
        IDEMPOTENT_WRITES.forEach((operation, status) -> {
            String[] parts = operation.split(" ");
            JsonNode responses = spec.get("paths").get(parts[1]).get(parts[0]).get("responses");
            Set<String> success = new HashSet<>();
            responses.propertyNames().forEach(code -> {
                if (code.startsWith("2")) {
                    success.add(code);
                }
            });
            if (!success.equals(Set.of(status))) {
                wrong.add(operation + " documents " + success + ", expected " + status);
            }
        });
        assertThat(wrong).isEmpty();
    }

    @Test
    @DisplayName("every operation's error responses carry the one ErrorResponse body")
    void errorResponses() {
        List<String> wrong = new ArrayList<>();
        eachOperation((name, op) -> {
            for (String status : List.of("400", "401", "403", "404", "409", "422", "429", "500", "503")) {
                String ref = op.at("/responses/" + status + "/content/application~1json/schema/$ref").stringValue();
                if (!"#/components/schemas/ErrorResponse".equals(ref)) {
                    wrong.add(name + " " + status);
                }
            }
        });
        assertThat(wrong).isEmpty();

        JsonNode error = schema("ErrorResponse");
        // NON_EMPTY: an empty details list is omitted, not sent as [].
        assertThat(texts(error.get("required"))).containsExactlyInAnyOrder("code", "message", "correlationId",
                "timestamp");
        assertThat(allowsNull(schema("ErrorDetail").at("/properties/field"))).isTrue();
    }

    @Test
    @DisplayName("headers the server insists on are documented as required, with their 412/428")
    void requiredHeaders() {
        JsonNode update = spec.at("/paths/~1api~1v1~1products~1{id}/put");
        assertThat(header(update, "If-Match").get("required").booleanValue()).isTrue();
        assertThat(texts(fieldNames(update.get("responses")))).contains("412", "428");

        JsonNode create = spec.at("/paths/~1api~1v1~1sales-orders/post");
        assertThat(header(create, "Idempotency-Key").get("required").booleanValue()).isTrue();
        assertThat(texts(fieldNames(create.get("responses")))).contains("428");

        // A price's first set has no version to match: If-Match optional there, so no 428.
        JsonNode price = spec.at("/paths/~1api~1v1~1products~1{productId}~1price/put");
        assertThat(header(price, "If-Match").get("required").booleanValue()).isFalse();
        assertThat(texts(fieldNames(price.get("responses")))).contains("412").doesNotContain("428");
    }

    private static JsonNode header(JsonNode operation, String name) {
        for (JsonNode parameter : operation.get("parameters")) {
            if ("header".equals(parameter.get("in").stringValue()) && name.equals(parameter.get("name").stringValue())) {
                return parameter;
            }
        }
        throw new AssertionError("no " + name + " header on " + operation);
    }

    private JsonNode fieldNames(JsonNode object) {
        return json.valueToTree(object.propertyNames());
    }
}
