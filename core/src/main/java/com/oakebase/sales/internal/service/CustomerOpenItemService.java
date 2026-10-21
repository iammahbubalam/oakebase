package com.oakebase.sales.internal.service;

import com.oakebase.accounting.api.query.OpenItemQuery;
import com.oakebase.accounting.api.type.OpenItemSide;
import com.oakebase.accounting.api.type.PartyType;
import com.oakebase.accounting.api.type.SourceDocType;
import com.oakebase.accounting.api.view.OpenItemView;
import com.oakebase.platform.api.security.AuthorizationService;
import com.oakebase.platform.api.security.ScopeRef;
import com.oakebase.sales.internal.permission.SalesPermission;
import com.oakebase.sales.internal.persistence.CustomerReceiptRepository;
import com.oakebase.sales.internal.persistence.SalesInvoiceRepository;
import com.oakebase.sales.internal.web.view.CustomerOpenItemResponse;
import com.oakebase.sales.internal.web.view.CustomerOpenItemsResponse;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * What a customer still owes and what they have paid ahead (core plan 43, X3c): the accounting module's open items for the
 * customer, with the invoice and receipt numbers sales knows. Gated like the customer statement: {@code SALES.READ} at the
 * organization, and the customer must be real and in it (rule 16).
 */
@Service
@Transactional(readOnly = true)
public class CustomerOpenItemService {

    private final OpenItemQuery openItems;
    private final SalesValidation validation;
    private final AuthorizationService authorization;
    private final SalesInvoiceRepository invoices;
    private final CustomerReceiptRepository receipts;

    CustomerOpenItemService(OpenItemQuery openItems, SalesValidation validation, AuthorizationService authorization,
                            SalesInvoiceRepository invoices, CustomerReceiptRepository receipts) {
        this.openItems = openItems;
        this.validation = validation;
        this.authorization = authorization;
        this.invoices = invoices;
        this.receipts = receipts;
    }

    public CustomerOpenItemsResponse of(UUID organizationId, UUID customerId, LocalDate asOf) {
        authorization.require(SalesPermission.READ, ScopeRef.organization(organizationId));
        validation.requireCustomerInOrg(customerId, organizationId);
        List<OpenItemView> items = openItems.itemsOf(organizationId, PartyType.CUSTOMER, customerId, asOf);

        Map<UUID, String> numbers = new HashMap<>();
        invoices.findAllById(idsOf(items, SourceDocType.SALES_INVOICE)).forEach(i -> numbers.put(i.getId(), i.getInvoiceNo()));
        receipts.findAllById(idsOf(items, SourceDocType.RECEIPT)).forEach(r -> numbers.put(r.getId(), r.getReceiptNo()));

        BigDecimal bills = BigDecimal.ZERO;
        BigDecimal credits = BigDecimal.ZERO;
        for (OpenItemView item : items) {
            if (item.side() == OpenItemSide.BILL) {
                bills = bills.add(item.open());
            } else {
                credits = credits.add(item.open());
            }
        }
        return new CustomerOpenItemsResponse(customerId, asOf,
                items.stream().map(item -> new CustomerOpenItemResponse(item.sourceDocType(), item.sourceDocId(),
                        numbers.get(item.sourceDocId()), item.entryNo(), item.occurredAt(), item.dueOn(), item.side(),
                        item.amount(), item.open())).toList(),
                bills, credits);
    }

    private static List<UUID> idsOf(List<OpenItemView> items, String sourceDocType) {
        return items.stream().filter(i -> sourceDocType.equals(i.sourceDocType())).map(OpenItemView::sourceDocId).distinct().toList();
    }
}
