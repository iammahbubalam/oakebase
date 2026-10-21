package com.oakebase.accounting.api.type;

import org.jspecify.annotations.Nullable;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * The situation an automated posting happens in - the questions account determination (core plan 43, X1) can ask. A
 * posting site fills what it knows and leaves the rest {@code null}; a posting rule is the same shape, naming the
 * situations it applies to. A field left {@code null} on a rule means "any".
 *
 * <p>The payment method and reason are the upper-case codes of the owning modules' enums ({@code CASH}, {@code RECOUNT}):
 * accounting does not import those modules, so it holds the codes, normalised to trimmed upper case.
 *
 * @param locationId        the place the business happened
 * @param orgUnitId         the org unit that answered for it. A document passes the one it was stamped with (rule 19); when
 *                          {@code null} and a location is named, determination falls back to the location's
 *                          <em>current</em> effective org unit - right for a posting made now, wrong for a late or
 *                          reversing one, so callers that have the stamp must pass it
 * @param productCategoryId the category of the product the line is about
 * @param paymentMethod     how it was settled
 * @param reasonCode        why stock moved (an adjustment reason)
 */
public record PostingContext(
        @Nullable UUID locationId,
        @Nullable UUID orgUnitId,
        @Nullable UUID productCategoryId,
        @Nullable String paymentMethod,
        @Nullable String reasonCode) {

    /** The field names a {@code DecisionTable} over these contexts uses, highest precedence first (plan 43, X1). */
    public static final List<String> PRECEDENCE = List.of("location", "orgUnit", "category", "payment", "reason");

    public PostingContext {
        paymentMethod = code(paymentMethod);
        reasonCode = code(reasonCode);
    }

    public static PostingContext none() {
        return new PostingContext(null, null, null, null, null);
    }

    public static PostingContext at(@Nullable UUID locationId) {
        return new PostingContext(locationId, null, null, null, null);
    }

    public PostingContext withOrgUnit(@Nullable UUID orgUnit) {
        return new PostingContext(locationId, orgUnit, productCategoryId, paymentMethod, reasonCode);
    }

    public PostingContext withProductCategory(@Nullable UUID category) {
        return new PostingContext(locationId, orgUnitId, category, paymentMethod, reasonCode);
    }

    public PostingContext withPaymentMethod(@Nullable String method) {
        return new PostingContext(locationId, orgUnitId, productCategoryId, method, reasonCode);
    }

    public PostingContext withReason(@Nullable String reason) {
        return new PostingContext(locationId, orgUnitId, productCategoryId, paymentMethod, reason);
    }

    /** True when nothing is named - which, on a rule, would make it the default. */
    public boolean isEmpty() {
        return locationId == null && orgUnitId == null && productCategoryId == null
                && paymentMethod == null && reasonCode == null;
    }

    /** The named fields only, keyed as {@link #PRECEDENCE} - the form a decision table takes. */
    public Map<String, Object> asConditions() {
        Map<String, Object> conditions = new LinkedHashMap<>();
        if (locationId != null) {
            conditions.put("location", locationId);
        }
        if (orgUnitId != null) {
            conditions.put("orgUnit", orgUnitId);
        }
        if (productCategoryId != null) {
            conditions.put("category", productCategoryId);
        }
        if (paymentMethod != null) {
            conditions.put("payment", paymentMethod);
        }
        if (reasonCode != null) {
            conditions.put("reason", reasonCode);
        }
        return conditions;
    }

    private static @Nullable String code(@Nullable String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.strip().toUpperCase(Locale.ROOT);
    }
}
