package com.oakebase.platform.internal.audit;

import java.util.Map;

/**
 * Minimal JSON for audit detail.
 *
 * <p>Hand-written rather than reaching for the application's object mapper, because the values that
 * end up here come from exception paths and half-built commands: a serialiser configured to fail on
 * an unexpected type would turn a logging call into the thing that breaks the request. This one
 * cannot fail — anything it does not understand becomes its {@code toString}.
 */
final class Json {

    private Json() {
    }

    static String of(Map<String, Object> detail) {
        if (detail == null || detail.isEmpty()) {
            return "{}";
        }
        StringBuilder json = new StringBuilder("{");
        detail.forEach((key, value) -> {
            if (json.length() > 1) {
                json.append(',');
            }
            json.append('"').append(escape(key)).append("\":");
            if (value == null) {
                json.append("null");
            } else if (value instanceof Number || value instanceof Boolean) {
                json.append(value);
            } else {
                json.append('"').append(escape(value.toString())).append('"');
            }
        });
        return json.append('}').toString();
    }

    private static String escape(String value) {
        StringBuilder escaped = new StringBuilder(value.length());
        for (char c : value.toCharArray()) {
            switch (c) {
                case '"' -> escaped.append("\\\"");
                case '\\' -> escaped.append("\\\\");
                case '\n' -> escaped.append("\\n");
                case '\r' -> escaped.append("\\r");
                case '\t' -> escaped.append("\\t");
                default -> {
                    if (c < 0x20) {
                        escaped.append(String.format("\\u%04x", (int) c));
                    } else {
                        escaped.append(c);
                    }
                }
            }
        }
        return escaped.toString();
    }
}
