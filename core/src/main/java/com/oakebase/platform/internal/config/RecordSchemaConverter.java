package com.oakebase.platform.internal.config;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.JavaType;
import io.swagger.v3.core.converter.AnnotatedType;
import io.swagger.v3.core.converter.ModelConverter;
import io.swagger.v3.core.converter.ModelConverterContext;
import io.swagger.v3.core.util.Json;
import io.swagger.v3.oas.models.media.Schema;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

import java.lang.reflect.RecordComponent;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Makes every schema generated from one of our records say which fields are present and which may
 * be null (core plan 18, E1) — the two facts a generated client's types are built from.
 *
 * <p><strong>Why a converter of our own.</strong> Springdoc honours {@code @Nullable}/{@code @NotNull}
 * only for request parameters flattened from a POJO; response bodies come from swagger-core's
 * {@code ModelResolver}, which treats every Java field as optional and says nothing about null.
 * JSpecify's {@code @Nullable} is a {@code TYPE_USE} annotation, so it is not even visible as a field
 * annotation — it is read here from {@link RecordComponent#getAnnotatedType()}.
 *
 * <p><strong>The rule.</strong> For a record in {@code com.oakebase}:
 * <ul>
 *   <li><em>required</em> — every component, because Jackson writes {@code null}s rather than
 *       omitting them, so every component is always present in a response. Not for request bodies
 *       (a {@code .request} package) or {@code shared} value types (used in requests too): there,
 *       "required" means the client must send it, which Bean Validation already says.</li>
 *   <li><em>nullable</em> — exactly the components annotated {@code @Nullable}. The annotation sits
 *       on the field itself, next to the code that can leave it null, not in a list here.</li>
 *   <li>A record annotated {@code @JsonInclude(NON_NULL/NON_EMPTY)} leaves such components out of
 *       the JSON instead — they are optional there, not nullable.</li>
 * </ul>
 * {@code OpenApiTruthIT} checks the result against real responses.
 *
 * <p><strong>Decimals are strings.</strong> Every {@link BigDecimal} is written as a JSON string
 * ({@link DecimalJsonConfig}), so its schema is {@code type: string, format: decimal} with the
 * pattern it always matches — not swagger-core's default {@code type: number}, which would tell a
 * generated client to parse money into a float.
 */
@Component
class RecordSchemaConverter implements ModelConverter {

    private static final String ROOT = "com.oakebase.";

    @Override
    public @Nullable Schema<?> resolve(AnnotatedType type, ModelConverterContext context,
                                       Iterator<ModelConverter> chain) {
        if (rawClass(type) == BigDecimal.class) {
            return decimal();
        }
        if (!chain.hasNext()) {
            return null;
        }
        Schema<?> schema = chain.next().resolve(type, context, chain);
        Class<?> raw = rawClass(type);
        if (schema == null || raw == null || !raw.isRecord() || !raw.getName().startsWith(ROOT)) {
            return schema;
        }
        Schema<?> model = definitionOf(schema, context);
        if (model == null || model.getProperties() == null) {
            return schema;
        }
        apply(raw, model);
        return schema;
    }

    private static void apply(Class<?> record, Schema<?> model) {
        @SuppressWarnings("rawtypes")
        Map<String, Schema> properties = model.getProperties();
        JsonInclude.Include inclusion = inclusionOf(record);
        List<String> required = new ArrayList<>();
        for (RecordComponent component : record.getRecordComponents()) {
            String name = component.getName();
            if (!properties.containsKey(name)) {
                continue;
            }
            boolean mayBeNull = component.getAnnotatedType().isAnnotationPresent(Nullable.class);
            if (omittedWhenEmpty(component, mayBeNull, inclusion)) {
                continue; // absent rather than null or empty: optional, and never sent as null
            }
            required.add(name);
            if (mayBeNull) {
                properties.put(name, nullable(properties.get(name)));
            }
        }
        if (describesResponses(record)) {
            model.setRequired(required);
        }
    }

    /**
     * A record that opts out of writing nulls ({@code ErrorResponse}: {@code NON_EMPTY}) leaves such a
     * component out of the JSON instead of sending {@code null} — and, for {@code NON_EMPTY}, leaves
     * an empty collection out too.
     */
    private static boolean omittedWhenEmpty(RecordComponent component, boolean mayBeNull,
                                            JsonInclude.Include inclusion) {
        return switch (inclusion) {
            case NON_NULL, NON_ABSENT -> mayBeNull;
            case NON_EMPTY -> mayBeNull || Collection.class.isAssignableFrom(component.getType())
                    || Map.class.isAssignableFrom(component.getType());
            default -> false;
        };
    }

    private static JsonInclude.Include inclusionOf(Class<?> record) {
        JsonInclude include = record.getAnnotation(JsonInclude.class);
        return include == null ? JsonInclude.Include.ALWAYS : include.value();
    }

    /** Request bodies and shared value types keep Bean Validation's own idea of "required". */
    private static boolean describesResponses(Class<?> record) {
        String name = record.getName();
        return !name.contains(".request.") && !name.startsWith(ROOT + "shared.");
    }

    /**
     * OpenAPI 3.1: {@code null} is a type. A plain property gains it in its {@code type} list; a
     * {@code $ref} cannot carry a type of its own, so it becomes {@code anyOf: [$ref, null]}.
     */
    @SuppressWarnings({"rawtypes", "unchecked"})
    private static Schema nullable(Schema property) {
        if (property.get$ref() != null) {
            Schema wrapper = new Schema();
            Schema nullType = new Schema();
            nullType.setTypes(Set.of("null")); // 3.1 serialises types; a plain type("null") comes out as {}
            wrapper.setAnyOf(List.of(property, nullType));
            return wrapper;
        }
        Set<String> types = new LinkedHashSet<>();
        if (property.getTypes() != null) {
            types.addAll(property.getTypes());
        } else if (property.getType() != null) {
            types.add(property.getType());
        }
        types.add("null");
        property.setTypes(types);
        return property;
    }

    /** Plain notation, optional sign, optional fraction: exactly what {@code DecimalJsonConfig} writes. */
    private static Schema<?> decimal() {
        Schema<?> schema = new Schema<>();
        schema.setTypes(new LinkedHashSet<>(Set.of("string")));
        schema.setFormat("decimal");
        schema.setPattern("^-?[0-9]+(\\.[0-9]+)?$");
        schema.setExample("375.0000");
        return schema;
    }

    /** The context holds the full definition; the resolver may hand back only a {@code $ref} to it. */
    private static @Nullable Schema<?> definitionOf(Schema<?> schema, ModelConverterContext context) {
        if (schema.get$ref() == null) {
            return schema;
        }
        String name = schema.get$ref().substring(schema.get$ref().lastIndexOf('/') + 1);
        return context.getDefinedModels().get(name);
    }

    private static @Nullable Class<?> rawClass(AnnotatedType type) {
        if (type.getType() instanceof Class<?> c) {
            return c;
        }
        if (type.getType() instanceof JavaType javaType) {
            return javaType.getRawClass();
        }
        JavaType constructed = Json.mapper().constructType(type.getType());
        return constructed == null ? null : constructed.getRawClass();
    }
}
