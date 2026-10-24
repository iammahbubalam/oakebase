package com.oakebase.purchasing.internal.service;

import com.oakebase.accounting.api.query.OpenItemQuery;
import com.oakebase.accounting.api.type.OpenItemSide;
import com.oakebase.accounting.api.type.PartyType;
import com.oakebase.accounting.api.view.OpenItemView;
import com.oakebase.platform.api.security.AuthorizationService;
import com.oakebase.platform.api.security.ScopeRef;
import com.oakebase.purchasing.internal.permission.PurchasingPermission;
import com.oakebase.purchasing.internal.web.response.SupplierOpenItemResponse;
import com.oakebase.purchasing.internal.web.response.SupplierOpenItemsResponse;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * What the business still owes a supplier and what it has paid ahead (core plan 43, X3d): the accounting module's open items for
 * the supplier, with the bill and payment numbers purchasing knows. Gated like the supplier statement: {@code PURCHASING.READ}
 * at the organization, and the supplier must be real and in it (rule 16).
 */
@Service
@Transactional(readOnly = true)
public class SupplierOpenItemService {

    private final OpenItemQuery openItems;
    private final PurchasingValidation validation;
    private final AuthorizationService authorization;
    private final JdbcTemplate jdbc;

    SupplierOpenItemService(OpenItemQuery openItems, PurchasingValidation validation, AuthorizationService authorization,
                            JdbcTemplate jdbc) {
        this.openItems = openItems;
        this.validation = validation;
        this.authorization = authorization;
        this.jdbc = jdbc;
    }

    public SupplierOpenItemsResponse of(UUID organizationId, UUID supplierId, LocalDate asOf) {
        authorization.require(PurchasingPermission.READ, ScopeRef.organization(organizationId));
        validation.requireActiveSupplierInOrg(supplierId, organizationId);
        List<OpenItemView> items = openItems.itemsOf(organizationId, PartyType.SUPPLIER, supplierId, asOf);

        // The numbers purchasing knows, in one statement: a bill's, a direct purchase's, a payment's.
        Map<UUID, String> numbers = new HashMap<>();
        jdbc.query("""
                SELECT d.id, d.no FROM (
                    SELECT id, invoice_no AS no FROM purchasing.supplier_invoice
                    UNION ALL
                    SELECT id, reference_no FROM purchasing.direct_purchase
                    UNION ALL
                    SELECT id, payment_no FROM purchasing.supplier_payment) d
                WHERE d.id = ANY (?)
                """, rs -> {
            numbers.put(rs.getObject("id", UUID.class), rs.getString("no"));
        }, (Object) items.stream().map(OpenItemView::sourceDocId).distinct().toArray(UUID[]::new));

        BigDecimal bills = BigDecimal.ZERO;
        BigDecimal credits = BigDecimal.ZERO;
        for (OpenItemView item : items) {
            if (item.side() == OpenItemSide.BILL) {
                bills = bills.add(item.open());
            } else {
                credits = credits.add(item.open());
            }
        }
        return new SupplierOpenItemsResponse(supplierId, asOf,
                items.stream().map(item -> new SupplierOpenItemResponse(item.sourceDocType(), item.sourceDocId(),
                        numbers.get(item.sourceDocId()), item.entryNo(), item.occurredAt(), item.dueOn(), item.side(),
                        item.amount(), item.open())).toList(),
                bills, credits);
    }

}
