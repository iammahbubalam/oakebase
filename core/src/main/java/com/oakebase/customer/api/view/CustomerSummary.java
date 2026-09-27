package com.oakebase.customer.api.view;

import com.oakebase.shared.Code;

import java.util.UUID;

/**
 * A customer's id, code and name — enough to label a reference on a document or a list row without
 * a lookup per row (core plan 19a). The <strong>current</strong> code and name, for display: not a
 * snapshot of what they were when the document was recorded.
 */
public record CustomerSummary(UUID id, Code code, String name) {
}
