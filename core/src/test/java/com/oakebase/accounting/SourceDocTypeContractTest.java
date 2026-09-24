package com.oakebase.accounting;

import com.oakebase.accounting.api.type.SourceDocType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Each module's {@code PaidDocumentType} is passed straight to {@code LedgerQuery.entriesForDocument}
 * by {@link Enum#name()}, so every constant must be a {@link SourceDocType} value — otherwise a
 * receipt or payment against it can never find the entry it settles. The enums cannot reference the
 * constants themselves, so this pins them.
 */
@DisplayName("source document types")
class SourceDocTypeContractTest {

    @Test
    @DisplayName("every sales PaidDocumentType names a SourceDocType")
    void salesPaidDocumentTypes() {
        assertThat(Arrays.stream(com.oakebase.sales.api.type.PaidDocumentType.values())
                .map(Enum::name))
                .containsExactly(SourceDocType.SALES_INVOICE);
    }

    @Test
    @DisplayName("every purchasing PaidDocumentType names a SourceDocType")
    void purchasingPaidDocumentTypes() {
        assertThat(Arrays.stream(com.oakebase.purchasing.api.type.PaidDocumentType.values())
                .map(Enum::name))
                .containsExactly(SourceDocType.SUPPLIER_INVOICE, SourceDocType.DIRECT_PURCHASE);
    }
}
