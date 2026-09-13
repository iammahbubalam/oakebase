package com.oakebase.supplier.api.type;

/**
 * Individual farmers/collectors are a first-class case for this business's supply chain, not an
 * edge case — a meaningful share of raw-material sourcing comes from people, not companies. They
 * carry an NID, never a BIN or trade license; registered companies carry the reverse.
 *
 * <p>Deliberately not cross-validated against {@code Supplier}'s identity-document fields — see
 * {@code Supplier}'s javadoc. This is a classification, not a constraint on which other fields may
 * be filled in.
 */
public enum SupplierKind {
    INDIVIDUAL,
    COMPANY
}
