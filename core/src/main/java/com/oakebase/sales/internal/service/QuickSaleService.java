package com.oakebase.sales.internal.service;

import com.oakebase.customer.api.command.CustomerRegistration;
import com.oakebase.customer.api.query.CustomerQuery;
import com.oakebase.customer.api.view.CustomerView;
import com.oakebase.platform.api.error.DomainException;
import com.oakebase.platform.api.idempotency.IdempotencyGuard;
import com.oakebase.platform.api.idempotency.IdempotentResult;
import com.oakebase.platform.api.security.AuthorizationService;
import com.oakebase.platform.api.security.ScopeRef;
import com.oakebase.platform.api.sequence.SequenceRef;
import com.oakebase.platform.api.sequence.SequenceService;
import com.oakebase.sales.api.type.PaidDocumentType;
import com.oakebase.sales.internal.domain.Delivery;
import com.oakebase.sales.internal.domain.SalesInvoice;
import com.oakebase.sales.internal.domain.SalesOrder;
import com.oakebase.sales.internal.permission.SalesPermission;
import com.oakebase.sales.internal.service.command.CreateSalesOrderCommand;
import com.oakebase.sales.internal.service.command.DeliveryLineCommand;
import com.oakebase.sales.internal.service.command.NewCustomerCommand;
import com.oakebase.sales.internal.service.command.QuickSaleCommand;
import com.oakebase.sales.internal.service.command.RecordCustomerReceiptCommand;
import com.oakebase.sales.internal.service.command.RecordDeliveryCommand;
import com.oakebase.sales.internal.service.command.RecordSalesInvoiceCommand;
import com.oakebase.sales.internal.service.command.SalesInvoiceLineCommand;
import com.oakebase.sales.internal.service.command.SalesOrderLineCommand;
import com.oakebase.sales.internal.web.view.CustomerReceiptResponse;
import com.oakebase.sales.internal.web.view.QuickSaleResponse;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

import static com.oakebase.sales.internal.error.SalesError.QUICK_SALE_CUSTOMER_REQUIRED;
import static com.oakebase.sales.internal.error.SalesError.QUICK_SALE_NOTHING_TO_PAY;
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
 * <p>Every permission the chain will need is checked first, before the up-front sequence grab below
 * locks any counter row — module-auditor, sixth pass: once numbers were pre-allocated, a caller
 * without {@code SALES.SELL} was row-locking the organization's document counters before being
 * refused. The same checks still run again inside each {@code doXxx} method; these are the early
 * copies. {@link SalesOrderService#doCreate} requires {@code SALES.SELL} at
 * {@code command.warehouseId()} (every document created here shares that same order/warehouse);
 * {@link SalesInvoiceService#doRecord} separately requires {@code SALES.READ} at the organization
 * (added after module-auditor found that check missing on the staged path — every real account this
 * flow is meant for is expected to hold organization-level READ alongside its warehouse-scoped SELL,
 * the module's own established two-tier grant convention, so this is not expected to change who a
 * legitimate quick-sale caller is); {@link CustomerReceiptService#doRecord} separately requires
 * {@code SALES.RECEIVE} if a receipt is requested — the deliberate segregation-of-duties split
 * {@link SalesPermission}'s own javadoc describes, enforced here for free by simply calling the same
 * method a staged receipt would.
 *
 * <p><strong>Every document number this call could need is grabbed up front, in one fixed order,
 * before any other lock in the chain is taken.</strong> Module-auditor, fifth pass, live: without
 * this, quick-sale acquired each sequence number at the point in its own chain that document is
 * normally created — the {@code SO-} number, then later the {@code DLV-} number (after {@link
 * SalesOrderService#doConfirm} had already locked stock in between), then later still the {@code
 * SINV-} number (after {@link DeliveryService#doDeliver} had already locked the fiscal period,
 * posting COGS, in between). A standalone staged call always locks its own one sequence number
 * before touching stock or the fiscal period at all. Quick-sale's own per-step numbering meant its
 * overall order for sequence-vs-stock and sequence-vs-period differed from a staged call's order
 * for those same two resources — reproduced live, twice: a staged delivery deadlocking against a
 * quick sale of the same product (quick-sale locked stock, then wanted the {@code DLV-} row a
 * staged delivery already held; the staged delivery locked the {@code DLV-} row, then wanted the
 * stock quick-sale already held), and a staged invoice deadlocking against a quick sale the same
 * way over the {@code SINV-} row and the fiscal period. Grabbing {@code SO-}/{@code DLV-}/{@code
 * SINV-} always, and {@code RCT-} only when a payment is actually requested (never allocating a
 * receipt number for a sale nothing pays right now — that would leave a permanent gap in the
 * receipt series for no receipt), all before {@link SalesOrderService#doConfirm} ever takes its
 * first stock lock, makes quick-sale's own order for every one of these pairs agree with every
 * staged call's own order for that same pair — there is now nowhere left for the two to invert.
 */
@Service
@Transactional(readOnly = true)
public class QuickSaleService {

    private final SalesOrderService salesOrders;
    private final DeliveryService deliveries;
    private final SalesInvoiceService invoices;
    private final CustomerReceiptService receipts;
    private final SequenceService sequences;
    private final AuthorizationService authorization;
    private final IdempotencyGuard idempotency;
    private final SalesMetrics metrics;
    private final CustomerQuery customerQuery;
    private final CustomerRegistration customerRegistration;

    QuickSaleService(SalesOrderService salesOrders, DeliveryService deliveries,
                     SalesInvoiceService invoices, CustomerReceiptService receipts,
                     SequenceService sequences, AuthorizationService authorization,
                     IdempotencyGuard idempotency, SalesMetrics metrics,
                     CustomerQuery customerQuery, CustomerRegistration customerRegistration) {
        this.salesOrders = salesOrders;
        this.deliveries = deliveries;
        this.invoices = invoices;
        this.receipts = receipts;
        this.sequences = sequences;
        this.authorization = authorization;
        this.idempotency = idempotency;
        this.customerQuery = customerQuery;
        this.customerRegistration = customerRegistration;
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
        boolean paysNow = command.amountPaidNow() != null && command.amountPaidNow().signum() > 0;
        if ((command.customerId() == null) == (command.newCustomer() == null)) {
            throw new DomainException(QUICK_SALE_CUSTOMER_REQUIRED,
                    "send either customerId or newCustomer, not " + (command.customerId() == null ? "neither" : "both"));
        }
        // A free sale posts no AR entry, so a receipt against it can only fail, as a 404 naming an
        // invoice the caller never saw (module-auditor, seventh pass). The obvious case — every
        // line priced at zero — is refused here, before any lock; a total that only rounds to
        // zero is caught against the invoice itself, below.
        if (paysNow && command.lines().stream()
                .allMatch(line -> line.unitPrice() != null && line.unitPrice().signum() == 0)) {
            throw nothingToPay(command);
        }

        // Before any lock is taken — see this class's own javadoc.
        authorization.require(SalesPermission.SELL, ScopeRef.warehouse(command.warehouseId()));
        // READ where the sale happens, not across the organization (core plan 19f.3): a counter
        // cashier sees their own warehouse's documents, not every branch's.
        authorization.require(SalesPermission.READ, ScopeRef.warehouse(command.warehouseId()));
        if (paysNow) {
            authorization.require(SalesPermission.RECEIVE, ScopeRef.organization(command.organizationId()));
        }
        UUID customerId = resolveCustomer(command);

        // Every document number this call will need, grabbed here, before doCreate's own SO- grab
        // and long before doConfirm's first stock lock — see this class's own javadoc.
        UUID org = command.organizationId();
        String orderNo = sequences.next(SequenceRef.of(org, "SALES_ORDER", "SO-"));
        String deliveryNo = sequences.next(SequenceRef.of(org, "DELIVERY", "DLV-"));
        String invoiceNo = sequences.next(SequenceRef.of(org, "SALES_INVOICE", "SINV-"));
        String receiptNo = paysNow ? sequences.next(SequenceRef.of(org, "CUSTOMER_RECEIPT", "RCT-")) : null;

        List<SalesOrderLineCommand> orderLines = command.lines().stream()
                .map(line -> new SalesOrderLineCommand(line.productId(), line.uomId(),
                        line.quantity(), line.unitPrice()))
                .toList();
        SalesOrder order = salesOrders.doCreate(new CreateSalesOrderCommand(command.organizationId(),
                command.branchId(), command.warehouseId(), customerId,
                command.sourceTemplateId(), command.occurredAt(), command.memo(), orderLines), orderNo);
        order = salesOrders.doConfirm(order);

        List<DeliveryLineCommand> deliveryLines = order.getLines().stream()
                .map(line -> new DeliveryLineCommand(line.getId(), line.getOrderedQuantity()))
                .toList();
        Delivery delivery = deliveries.doDeliver(order, new RecordDeliveryCommand(order.getId(),
                command.occurredAt(), command.memo(), deliveryLines), deliveryNo);

        // No unitPrice: each line bills from its order line's quote, so 3 DOZEN @ 100 is 300.0000
        // (plan 15), not 36 x a money-scale base price.
        List<SalesInvoiceLineCommand> invoiceLines = delivery.getLines().stream()
                .map(line -> new SalesInvoiceLineCommand(line.getId(), line.getQuantity(), null))
                .toList();
        SalesInvoice invoice = invoices.doRecordOwnDelivery(new RecordSalesInvoiceCommand(
                command.organizationId(), command.branchId(), customerId,
                command.occurredAt(), command.memo(), invoiceLines), invoiceNo);

        CustomerReceiptResponse receipt = null;
        if (paysNow && invoice.isFree()) {
            throw nothingToPay(command);
        }
        if (paysNow) {
            receipt = receipts.doRecord(new RecordCustomerReceiptCommand(command.organizationId(),
                    command.branchId(), customerId, command.amountPaidNow(),
                    command.paymentMethod(), command.reference(), command.occurredAt(),
                    command.memo(), PaidDocumentType.SALES_INVOICE, invoice.getId()), receiptNo);
        }

        metrics.documentPosted("quick_sale");
        // Built last, after the receipt (if any) — SalesInvoiceService.toResponse computes
        // paymentStatus live, so calling it before the receipt exists would show UNPAID for an
        // invoice this same request just paid in full.
        return new QuickSaleResponse(salesOrders.toResponse(order),
                deliveries.toResponse(delivery), invoices.toResponse(invoice), receipt);
    }

    /**
     * The buyer: by id, or named at the counter (plan 16) — the customer already holding that phone
     * number if there is one, otherwise a new customer registered now, in this same transaction, so
     * a sale that fails (or an idempotent replay) leaves no stray customer behind. Registering needs
     * {@code CUSTOMER.MANAGE}; without it, the counter can still sell to existing customers.
     */
    private UUID resolveCustomer(QuickSaleCommand command) {
        if (command.customerId() != null) {
            return command.customerId();
        }
        NewCustomerCommand buyer = command.newCustomer();
        return customerQuery.findByPhone(command.organizationId(), buyer.phone())
                .map(CustomerView::id)
                .orElseGet(() -> customerRegistration.registerAtCounter(command.organizationId(),
                        buyer.name(), buyer.phone(), buyer.priceCategory()).id());
    }

    private static DomainException nothingToPay(QuickSaleCommand command) {
        return new DomainException(QUICK_SALE_NOTHING_TO_PAY,
                "amountPaidNow is " + command.amountPaidNow() + " but the sale's invoice totals zero");
    }

    private String scopedKey(String idempotencyKey) {
        return authorization.current().id() + ":" + idempotencyKey;
    }
}
