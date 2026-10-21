package com.oakebase.sales.internal.web.request;

/**
 * Upper bounds on a single sales document's request, shared by every request that carries lines.
 *
 * <p>Every line costs several queries and row locks inside one transaction, and {@code line_no} is a
 * {@code smallint}. Unbounded, one request could hold stock and period locks for as long as it
 * liked (module-auditor, sixth pass). 500 lines is well past any real order for this business; a
 * larger one should be split into several documents.
 */
final class DocumentLimits {

    static final int MAX_LINES = 500;

    /** Matches one receipt may make in one request: each is locked and checked inside one transaction. */
    static final int MAX_RECEIPT_ALLOCATIONS = 200;

    private DocumentLimits() {
    }
}
