package com.oakebase.sales.internal.service;

import com.oakebase.platform.api.error.DomainException;
import com.oakebase.platform.api.idempotency.IdempotencyGuard;
import com.oakebase.platform.api.idempotency.IdempotentResult;
import com.oakebase.platform.api.security.AuthorizationService;
import com.oakebase.sales.api.type.PaidDocumentType;
import com.oakebase.sales.internal.domain.Delivery;
import com.oakebase.sales.internal.domain.SalesInvoice;
import com.oakebase.sales.internal.domain.SalesOrder;
import com.oakebase.sales.internal.domain.SalesOrderLine;
import com.oakebase.sales.internal.service.command.CreateSalesOrderCommand;
import com.oakebase.sales.internal.service.command.DeliveryLineCommand;
import com.oakebase.sales.internal.service.command.QuickSaleCommand;
import com.oakebase.sales.internal.service.command.RecordCustomerReceiptCommand;
import com.oakebase.sales.internal.service.command.RecordDeliveryCommand;
import com.oakebase.sales.internal.service.command.RecordSalesInvoiceCommand;
import com.oakebase.sales.internal.service.command.SalesInvoiceLineCommand;
import com.oakebase.sales.internal.service.command.SalesOrderLineCommand;
import com.oakebase.sales.internal.web.response.CustomerReceiptResponse;
import com.oakebase.sales.internal.web.response.QuickSaleResponse;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import static com.oakebase.sales.internal.error.SalesError.QUICK_SALE_PAYMENT_METHOD_REQUIRED;

/**
 * The instant-sale orchestration (plan 14's own "Why") — one call, one transaction, driving
 * {@link SalesOrderService}/{@link DeliveryService}/{@link SalesInvoiceService} (and
 * {@link CustomerReceiptService}, if {@code amountPaidNow} is given) back-to-back through their
 * package-visible {@code doXxx} methods, never the {@code IdempotencyGuard}-wrapped public ones —
 * this class owns the one idempotency key for the whole orchestration. There is no separate
 * "instant" document type or code path below this class: every document it creates is the same
 * {@code SalesOrder}/{@code Delivery}/{@code SalesInvoice}/{@code CustomerReceipt} a staged sale
 * produces, just driven through immediately instead of over several calls across several days.
 *
 * <p>No authorization check of its own — {@link SalesOrderService#doCreate} already requires
 * {@code SALES.SELL} at {@code command.warehouseId()} before anything is written, which is the
 * first permission this chain needs (every document created here shares that same order/warehouse);
 * {@link SalesInvoiceService#doRecord} separately requires {@code SALES.READ} at the organization
 * (added after module-auditor found that check missing on the staged path — every real account this
 * flow is meant for is expected to hold organization-level READ alongside its warehouse-scoped SELL,
 * the module's own established two-tier grant convention, so this is not expected to change who a
 * legitimate quick-sale caller is); {@link CustomerReceiptService#doRecord} separately requires
 * {@code SALES.RECEIVE} if a receipt is requested — the deliberate segregation-of-duties split
 * {@link SalesPermission}'s own javadoc describes, enforced here for free by simply calling the same
 * method a staged receipt would.
 */
@Service
@Transactional(readOnly = true)
public class QuickSaleService {

    private final SalesOrderService salesOrders;
    private final DeliveryService deliveries;
    private final SalesInvoiceService invoices;
    private final CustomerReceiptService receipts;
    private final AuthorizationService authorization;
    private final IdempotencyGuard idempotency;
    private final SalesMetrics metrics;

    QuickSaleService(SalesOrderService salesOrders, DeliveryService deliveries,
                     SalesInvoiceService invoices, CustomerReceiptService receipts,
                     AuthorizationService authorization, IdempotencyGuard idempotency,
                     SalesMetrics metrics) {
        this.salesOrders = salesOrders;
        this.deliveries = deliveries;
        this.invoices = invoices;
        this.receipts = receipts;
        this.authorization = authorization;
        this.idempotency = idempotency;
        this.metrics = metrics;
    }

    @Transactional
    public IdempotentResult<QuickSaleResponse> sell(String idempotencyKey, QuickSaleCommand command) {
        return idempotency.execute("sales.quickSale.sell", scopedKey(idempotencyKey),
                command, 201, QuickSaleResponse.class, () -> doSell(command));
    }

    private QuickSaleResponse doSell(QuickSaleCommand command) {
        // Guarded here, not left to CustomerReceipt.record's own Objects.requireNonNull — a caller
        // mistake (amountPaidNow without paymentMethod) was surfacing as an NPE -> COMMON.UNEXPECTED
        // 500 instead of a clean validation error (module-auditor, live; guide §6.3: guard a public
        // method's inputs in that method, not several calls downstream).
        if (command.amountPaidNow() != null && command.amountPaidNow().signum() > 0
                && command.paymentMethod() == null) {
            throw new DomainException(QUICK_SALE_PAYMENT_METHOD_REQUIRED,
                    "amountPaidNow is " + command.amountPaidNow() + " but no paymentMethod was given");
        }

        List<SalesOrderLineCommand> orderLines = command.lines().stream()
                .map(line -> new SalesOrderLineCommand(line.productId(), line.uomId(),
                        line.quantity(), line.unitPrice()))
                .toList();
        SalesOrder order = salesOrders.doCreate(new CreateSalesOrderCommand(command.organizationId(),
                command.branchId(), command.warehouseId(), command.customerId(),
                command.sourceTemplateId(), command.occurredAt(), command.memo(), orderLines));
        order = salesOrders.doConfirm(order);

        List<DeliveryLineCommand> deliveryLines = order.getLines().stream()
                .map(line -> new DeliveryLineCommand(line.getId(), line.getOrderedQuantity()))
                .toList();
        Delivery delivery = deliveries.doDeliver(order, new RecordDeliveryCommand(order.getId(),
                command.occurredAt(), command.memo(), deliveryLines));

        Map<UUID, BigDecimal> unitPriceByOrderLine = order.getLines().stream()
                .collect(Collectors.toMap(SalesOrderLine::getId, SalesOrderLine::getUnitPrice));
        List<SalesInvoiceLineCommand> invoiceLines = delivery.getLines().stream()
                .map(line -> new SalesInvoiceLineCommand(line.getId(), line.getQuantity(),
                        unitPriceByOrderLine.get(line.getSalesOrderLineId())))
                .toList();
        SalesInvoice invoice = invoices.doRecord(new RecordSalesInvoiceCommand(
                command.organizationId(), command.branchId(), command.customerId(),
                command.occurredAt(), command.memo(), invoiceLines));

        CustomerReceiptResponse receipt = null;
        if (command.amountPaidNow() != null && command.amountPaidNow().signum() > 0) {
            receipt = receipts.doRecord(new RecordCustomerReceiptCommand(command.organizationId(),
                    command.branchId(), command.customerId(), command.amountPaidNow(),
                    command.paymentMethod(), command.reference(), command.occurredAt(),
                    command.memo(), PaidDocumentType.SALES_INVOICE, invoice.getId()));
        }

        metrics.documentPosted("quick_sale");
        // Built last, after the receipt (if any) — SalesInvoiceService.toResponse computes
        // paymentStatus live, so calling it before the receipt exists would show UNPAID for an
        // invoice this same request just paid in full.
        return new QuickSaleResponse(SalesOrderService.toResponse(order),
                DeliveryService.toResponse(delivery), invoices.toResponse(invoice), receipt);
    }

    private String scopedKey(String idempotencyKey) {
        return authorization.current().id() + ":" + idempotencyKey;
    }
}
