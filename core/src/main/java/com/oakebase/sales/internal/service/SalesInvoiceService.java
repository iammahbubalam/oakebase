package com.oakebase.sales.internal.service;

import com.oakebase.accounting.api.command.JournalCommand;
import com.oakebase.accounting.api.command.JournalLineCommand;
import com.oakebase.accounting.api.command.PostingService;
import com.oakebase.accounting.api.query.LedgerQuery;
import com.oakebase.accounting.api.query.PaymentTermQuery;
import com.oakebase.accounting.api.view.InstalmentView;
import com.oakebase.accounting.api.type.AccountRole;
import com.oakebase.accounting.api.type.PostingContext;
import com.oakebase.accounting.api.type.SourceDocType;
import com.oakebase.catalog.api.view.ProductSummary;
import com.oakebase.customer.api.view.CustomerSummary;
import com.oakebase.sales.api.type.PaymentStatus;
import com.oakebase.organization.api.view.LocationView;
import com.oakebase.organization.api.query.OrganizationQuery;
import com.oakebase.platform.api.audit.AuditLog;
import com.oakebase.platform.api.error.DomainException;
import com.oakebase.platform.api.idempotency.IdempotencyGuard;
import com.oakebase.platform.api.idempotency.IdempotentResult;
import com.oakebase.platform.api.jdbc.DocumentKeyset;
import com.oakebase.platform.api.security.AuthorizationService;
import com.oakebase.platform.api.security.ScopeRef;
import com.oakebase.platform.api.sequence.SequenceRef;
import com.oakebase.platform.api.sequence.SequenceService;
import com.oakebase.platform.api.web.Cursor;
import com.oakebase.platform.api.web.CursorPage;
import com.oakebase.sales.internal.domain.DeliveryLine;
import com.oakebase.sales.internal.domain.SalesInvoice.SalesInvoiceLineSpec;
import com.oakebase.sales.internal.domain.SalesInvoice;
import com.oakebase.sales.internal.domain.SalesInvoiceLine;
import com.oakebase.sales.internal.domain.SalesOrderLine;
import com.oakebase.sales.internal.permission.SalesPermission;
import com.oakebase.sales.internal.persistence.DeliveryBillingFacts;
import com.oakebase.sales.internal.persistence.DeliveryLineRepository;
import com.oakebase.sales.internal.persistence.DeliveryRepository;
import com.oakebase.sales.internal.persistence.SalesInvoiceLineRepository;
import com.oakebase.sales.internal.persistence.SalesInvoiceRepository;
import com.oakebase.sales.internal.persistence.SalesOrderRepository;
import com.oakebase.sales.internal.service.SalesPaymentStatusReader.PaymentSummary;
import com.oakebase.sales.internal.service.command.RecordSalesInvoiceCommand;
import com.oakebase.sales.internal.service.command.SalesInvoiceLineCommand;
import com.oakebase.sales.internal.web.view.SalesInvoiceLineResponse;
import com.oakebase.sales.internal.web.view.SalesInvoiceResponse;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Optional;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import static com.oakebase.sales.internal.error.SalesError.DELIVERY_LINE_NOT_FOUND;
import static com.oakebase.sales.internal.error.SalesError.DELIVERY_LINE_NOT_INVOICEABLE;
import static com.oakebase.sales.internal.error.SalesError.SALES_INVOICE_NOT_FOUND;

/**
 * The transaction boundary for {@link SalesInvoice} — locks every referenced {@code DeliveryLine}
 * (mirrors {@code GoodsReceiptLineRepository.findForUpdate}'s own double-billing-race reasoning),
 * builds the aggregate (which validates remaining-quantity itself), then posts
 * {@code Dr AR_CONTROL[customer] / Cr SALES_REVENUE} — no VAT line, ever, in V1 (plan 14's "Why").
 *
 * <p>Requires {@code SALES.READ} at the invoice's location first, before any caller-supplied id is
 * validated or locked (rule 16 — module-auditor found this ordering violated live). An invoice is a
 * location's: it may consolidate several deliveries of one customer, but only deliveries <em>that same
 * location</em> made — a line from another location's delivery is refused as not found, so one location can
 * neither bill nor learn about another's — and {@code SALES.SELL} is checked at that one location.
 */
@Service
@Transactional(readOnly = true)
public class SalesInvoiceService {

    private static final String SOURCE_DOC_TYPE = SourceDocType.SALES_INVOICE;

    private final SalesInvoiceRepository invoices;
    private final SalesInvoiceLineRepository invoiceLines;
    private final DeliveryRepository deliveries;
    private final DeliveryLineRepository deliveryLines;
    private final SalesOrderRepository orders;
    private final SalesValidation validation;
    private final SalesRequiredAccounts requiredAccounts;
    private final SalesPaymentStatusReader paymentStatusReader;
    private final PostingService posting;
    private final SequenceService sequences;
    private final AuthorizationService authorization;
    private final AuditLog audit;
    private final IdempotencyGuard idempotency;
    private final SalesMetrics metrics;
    private final SalesLabels labels;
    private final JdbcTemplate jdbc;
    private final SalesListPlaces places;
    private final PaymentTermQuery paymentTerms;
    private final OrganizationQuery organizations;
    private final LedgerQuery ledger;

    SalesInvoiceService(SalesInvoiceRepository invoices, SalesInvoiceLineRepository invoiceLines,
                       DeliveryRepository deliveries, DeliveryLineRepository deliveryLines,
                       SalesOrderRepository orders, SalesValidation validation, SalesRequiredAccounts requiredAccounts,
                       SalesPaymentStatusReader paymentStatusReader, PostingService posting,
                       SequenceService sequences, AuthorizationService authorization, AuditLog audit,
                       IdempotencyGuard idempotency, SalesMetrics metrics, SalesLabels labels,
                       JdbcTemplate jdbc, SalesListPlaces places, PaymentTermQuery paymentTerms,
                       OrganizationQuery organizations, LedgerQuery ledger) {
        this.paymentTerms = paymentTerms;
        this.organizations = organizations;
        this.ledger = ledger;
        this.places = places;
        this.labels = labels;
        this.jdbc = jdbc;
        this.invoices = invoices;
        this.invoiceLines = invoiceLines;
        this.deliveries = deliveries;
        this.deliveryLines = deliveryLines;
        this.orders = orders;
        this.validation = validation;
        this.requiredAccounts = requiredAccounts;
        this.paymentStatusReader = paymentStatusReader;
        this.posting = posting;
        this.sequences = sequences;
        this.authorization = authorization;
        this.audit = audit;
        this.idempotency = idempotency;
        this.metrics = metrics;
    }

    // ---------------------------------------------------------------- commands

    @Transactional
    public IdempotentResult<SalesInvoiceResponse> record(String idempotencyKey,
                                                          RecordSalesInvoiceCommand command) {
        return idempotency.execute("sales.salesInvoice.record", scopedKey(idempotencyKey),
                command, 201, SalesInvoiceResponse.class, () -> toResponse(doRecord(command)));
    }

    /** Package-visible for {@code QuickSaleService} — called directly (not through the
     *  {@code IdempotencyGuard}-wrapped public {@link #record}) against the delivery lines just
     *  created moments earlier in the same transaction. Returns the entity, not the response DTO:
     *  {@code QuickSaleService} still has a {@code CustomerReceipt} left to post against this same
     *  invoice, and {@link #toResponse} computes {@code paymentStatus} live — called too early, the
     *  response it builds would show {@code UNPAID} for an invoice the caller's own request just
     *  paid in full moments later in the same transaction. Grabs its own {@code SINV-} number. */
    SalesInvoice doRecord(RecordSalesInvoiceCommand command) {
        return doRecord(command, null);
    }

    /** As {@link #doRecord(RecordSalesInvoiceCommand)}, but takes an already-allocated {@code SINV-}
     *  number instead of grabbing its own when {@code preAllocatedInvoiceNo} is non-null — see
     *  {@code SalesOrderService.doCreate}'s twin overload and {@code QuickSaleService.doSell}'s own
     *  javadoc for why. */
    SalesInvoice doRecord(RecordSalesInvoiceCommand command, String preAllocatedInvoiceNo) {
        // Checked first, before any id the caller supplied is validated or locked — module-auditor,
        // live: location/customer/delivery-line validation used to run first, so a caller with no
        // sales permission at all could fingerprint which foreign ids were real by which of three
        // different error codes came back, one probe at a time. READ at the invoice's own location.
        authorization.require(SalesPermission.READ, ScopeRef.location(command.locationId()));
        LocationView where = validation.requireActiveLocation(command.locationId(), command.organizationId());
        validation.requireCustomerInOrg(command.customerId(), command.organizationId());

        // Every referenced delivery line is locked exactly once, in id order — sorted so two
        // concurrent invoices naming the same two lines in opposite orders cannot deadlock, and so a
        // caller-supplied order in a single request cannot let two lines in the SAME request both
        // name the same delivery line and each see a stale "alreadyBilled" total. billedSoFar tracks
        // what THIS request has already committed to each delivery line, on top of what previous
        // requests billed. Mirrors SupplierInvoiceService.doRecord exactly.
        List<UUID> distinctLineIds = command.lines().stream()
                .map(SalesInvoiceLineCommand::deliveryLineId).distinct().sorted().toList();
        Map<UUID, DeliveryLine> lockedLines = new LinkedHashMap<>();
        for (UUID deliveryLineId : distinctLineIds) {
            DeliveryLine line = deliveryLines.findForUpdate(deliveryLineId)
                    .orElseThrow(() -> DomainException.notFound(DELIVERY_LINE_NOT_FOUND, "delivery line",
                            deliveryLineId));
            lockedLines.put(deliveryLineId, line);
        }

        // Everything else about those lines, read once for the whole invoice now that every line
        // is locked — module-auditor, seventh pass: this was about five single-row queries per
        // line, all under the locks above.
        Set<UUID> deliveryIds = lockedLines.values().stream()
                .map(DeliveryLine::getDeliveryId).collect(Collectors.toSet());
        Map<UUID, DeliveryBillingFacts> factsByDelivery = deliveries.findBillingFacts(deliveryIds).stream()
                .collect(Collectors.toMap(DeliveryBillingFacts::id, facts -> facts));
        Set<UUID> reversedDeliveries = deliveries.findReversedAmong(deliveryIds);
        for (DeliveryLine line : lockedLines.values()) {
            DeliveryBillingFacts facts = factsByDelivery.get(line.getDeliveryId());
            if (facts == null) {
                throw new IllegalStateException("delivery line " + line.getId() + " has no parent delivery");
            }
            if (!facts.customerId().equals(command.customerId()) || !facts.locationId().equals(command.locationId())) {
                // Same code a genuinely nonexistent id gets (rule 16) — a real delivery line
                // belonging to a delivery for a different customer, or another location's sale, must
                // not be distinguishable from one that simply isn't there.
                throw DomainException.notFound(DELIVERY_LINE_NOT_FOUND, "delivery line", line.getId());
            }
            // CRITICAL (module-auditor, live): neither half of a reversal pair may ever be billed.
            // A delivery that has been reversed no longer represents goods that left the location —
            // reversing gives stock back and restores the order's own capacity, but nothing before
            // this checked whether the line being invoiced belonged to the delivery that was
            // reversed, so AR and revenue posted for stock physically back on the shelf. The mirror
            // (reversal) delivery's own lines are equally unbillable — they represent goods coming
            // back, not going out, even though DeliveryLine.quantity is stored positive for both.
            if (reversedDeliveries.contains(facts.id()) || facts.reversalOfId() != null) {
                throw new DomainException(DELIVERY_LINE_NOT_INVOICEABLE,
                        "delivery line " + line.getId() + "'s delivery has been reversed, or is "
                                + "itself a reversal, and cannot be billed");
            }
        }
        authorization.require(SalesPermission.SELL, ScopeRef.location(command.locationId()));

        Map<UUID, BigDecimal> billedBefore = new LinkedHashMap<>();
        for (Object[] row : invoiceLines.sumQuantityByDeliveryLineIds(distinctLineIds)) {
            billedBefore.put((UUID) row[0], (BigDecimal) row[1]);
        }
        Map<UUID, SalesOrderLine> orderLines = orderLinesOf(lockedLines.values());
        Map<UUID, BigDecimal> billedSoFar = new LinkedHashMap<>();
        List<SalesInvoiceLineSpec> specs = new ArrayList<>();
        for (SalesInvoiceLineCommand line : command.lines()) {
            DeliveryLine deliveryLine = lockedLines.get(line.deliveryLineId());
            BigDecimal alreadyBilled = billedBefore.getOrDefault(deliveryLine.getId(), BigDecimal.ZERO)
                    .add(billedSoFar.getOrDefault(deliveryLine.getId(), BigDecimal.ZERO));
            specs.add(lineSpec(line, deliveryLine, orderLines.get(deliveryLine.getSalesOrderLineId()),
                    alreadyBilled));
            billedSoFar.merge(deliveryLine.getId(), line.quantity(), BigDecimal::add);
        }

        String invoiceNo = preAllocatedInvoiceNo != null ? preAllocatedInvoiceNo
                : sequences.next(SequenceRef.of(command.organizationId(), "SALES_INVOICE", "SINV-"));
        SalesInvoice invoice = SalesInvoice.record(command.organizationId(), command.locationId(),
                where.effectiveOrgUnitId(), command.customerId(), invoiceNo, command.occurredAt(), command.memo(),
                authorization.current().id(), specs);
        SalesInvoice saved = invoices.saveAndFlush(invoice);

        postSalesInvoiceJournalEntry(saved, lockedLines, command.paymentTermId());
        metrics.documentPosted("sales_invoice");
        return saved;
    }

    // ---------------------------------------------------------------- queries

    public SalesInvoiceResponse getById(UUID id) {
        return toResponse(requireReadable(id));
    }

    /**
     * The organization's sales invoices, newest first by {@code (occurred_at, id)} (core plan 18e),
     * each with its live payment status — one ledger read for the whole page. Covers every location the
     * caller's {@code SALES.READ} reaches, narrowed to {@code locationId} and/or to invoices stamped with
     * {@code orgUnitId} or a unit beneath it (core plan 25). Out of scope reads as an empty page (rule 16). No {@code paymentStatus} filter: the status is computed from
     * {@code accounting}, not a column this query can see (owner, 2026-09-27; backlog).
     */
    @Transactional(readOnly = true)
    public CursorPage<SalesInvoiceResponse> list(UUID organizationId, UUID locationId, UUID orgUnitId,
                                                 UUID customerId, Instant from, Instant to, Set<PaymentStatus> paymentStatus, String q, String cursor, int limit) {
        Optional<List<DocumentKeyset.Condition>> where = places.conditions(organizationId, locationId, orgUnitId)
                .map(c -> DocumentKeyset.and(c, DocumentKeyset.containing(q, "invoice_no")));
        if (where.isEmpty()) {
            return CursorPage.empty();
        }
        int size = Cursor.limit(limit);
        if (paymentStatus != null && !paymentStatus.isEmpty()) {
            // Payment status lives in the ledger, so rows are read in chunks and filtered (core plan 21e).
            DocumentKeyset.Filtered filtered = DocumentKeyset.pageKeeping(jdbc, "sales.sales_invoice", organizationId,
                    SalesOrderService.withPlaces(where.get(), DocumentKeyset.filters("customer_id", customerId)), from, to, cursor, LIST_TAG, size,
                    chunk -> withStatus(chunk, paymentStatus));
            return respond(filtered.rows(), filtered.nextCursor());
        }
        List<DocumentKeyset.Row> rows = DocumentKeyset.page(jdbc, "sales.sales_invoice", organizationId,
                SalesOrderService.withPlaces(where.get(), DocumentKeyset.filters("customer_id", customerId)), from, to, DocumentKeyset.after(cursor, LIST_TAG), size);
        List<DocumentKeyset.Row> kept = rows.size() > size ? rows.subList(0, size) : rows;
        return respond(kept, rows.size() > size ? DocumentKeyset.next(LIST_TAG, kept.getLast()) : null);
    }

    private CursorPage<SalesInvoiceResponse> respond(List<DocumentKeyset.Row> kept, String nextCursor) {
        List<SalesInvoice> documents = invoices.findAllWithLinesByIdIn(kept.stream().map(DocumentKeyset.Row::id).toList());
        Map<UUID, SalesInvoice> byId = new HashMap<>();
        documents.forEach(d -> byId.put(d.getId(), d));
        return new CursorPage<>(toResponses(kept.stream().map(r -> byId.get(r.id())).toList()), nextCursor);
    }

    /** The rows of one chunk whose live payment status is among {@code wanted} — one ledger read. */
    private List<DocumentKeyset.Row> withStatus(List<DocumentKeyset.Row> chunk, Set<PaymentStatus> wanted) {
        Map<UUID, SalesInvoice> byId = new HashMap<>();
        invoices.findAllWithLinesByIdIn(chunk.stream().map(DocumentKeyset.Row::id).toList())
                .forEach(d -> byId.put(d.getId(), d));
        Map<UUID, BigDecimal> totals = new HashMap<>();
        byId.values().forEach(d -> totals.put(d.getId(), d.postedTotal()));
        Map<UUID, PaymentSummary> payments = paymentStatusReader.summarizeAll(SOURCE_DOC_TYPE, totals);
        return chunk.stream().filter(r -> wanted.contains(payments.get(r.id()).status())).toList();
    }

    private static final String LIST_TAG = "sales-invoices";

    // ---------------------------------------------------------------- helpers

    /**
     * A line without a {@code unitPrice} is priced from its order line's quote (plan 15): the
     * cumulative amount for this delivery line's billed quantity after, minus before — so billing a
     * delivery in parts adds up to exactly what billing it at once would, and 3 DOZEN @ 100 bills
     * 300.0000, not 36 x 8.3333. Cumulative per delivery line, not per order line, because the
     * delivery line is what this command has locked. A line with a {@code unitPrice} bills exactly
     * that, per base unit, as before.
     */
    private static SalesInvoiceLineSpec lineSpec(SalesInvoiceLineCommand line, DeliveryLine deliveryLine,
                                                 SalesOrderLine orderLine, BigDecimal alreadyBilled) {
        if (line.unitPrice() != null) {
            return new SalesInvoiceLineSpec(deliveryLine.getId(), line.quantity(), line.unitPrice(), null,
                    deliveryLine.getQuantity(), alreadyBilled);
        }
        return new SalesInvoiceLineSpec(deliveryLine.getId(), line.quantity(), orderLine.getUnitPrice(),
                orderLine.amountFor(alreadyBilled, line.quantity()), deliveryLine.getQuantity(), alreadyBilled);
    }

    /** The order lines behind these delivery lines, by id. Read without a lock: the quote on an
     *  order line never changes after the order is created. */
    private Map<UUID, SalesOrderLine> orderLinesOf(Collection<DeliveryLine> lines) {
        Set<UUID> orderIds = lines.stream().map(DeliveryLine::getSalesOrderId).collect(Collectors.toSet());
        return orders.findAllById(orderIds).stream()
                .flatMap(order -> order.getLines().stream())
                .collect(Collectors.toMap(SalesOrderLine::getId, orderLine -> orderLine));
    }

    /** Dr AR_CONTROL[customer] / Cr SALES_REVENUE, one entry per invoice, for the full billed
     *  amount — net only, no VAT line (plan 14's "Why").
     *
     *  <p>Nothing is posted for a zero-total invoice (free goods): accounting refuses an all-zero
     *  line, and nothing is owed. The date is still checked against the fiscal calendar, exactly
     *  as posting would (see {@code DeliveryService.postCogsJournalEntry}). Such an invoice has no
     *  AR entry, so it reads as {@code PAID} ({@code SalesPaymentStatusReader}) and cannot be
     *  named by a receipt ({@code SALES.PAID_DOCUMENT_NOT_PAYABLE}). */
    private void postSalesInvoiceJournalEntry(SalesInvoice invoice, Map<UUID, DeliveryLine> lockedLines, UUID paymentTermId) {
        if (invoice.isFree()) {
            posting.requireOpenPeriod(invoice.getOrganizationId(), invoice.getOccurredAt());
            return;
        }
        UUID arAccount = requiredAccounts.require(invoice.getOrganizationId(), AccountRole.AR_CONTROL);
        BigDecimal total = invoice.postedTotal();
        String description = "Sales invoice " + invoice.getInvoiceNo();

        List<JournalLineCommand> lines = new ArrayList<>();
        // The receivable: one line, or one per instalment when the invoice is to be paid in parts - each with its due date, in
        // due order, so a payment settles the earliest instalment first (the engine matches in line order).
        for (InstalmentView instalment : instalmentsOf(invoice, total, paymentTermId)) {
            lines.add(new JournalLineCommand(arAccount, instalment.amount(), BigDecimal.ZERO, invoice.getCustomerId(),
                    null, null, null, description).fallingDueOn(instalment.dueOn()));
        }
        // Revenue by the account the organization's posting rules choose for each billed product's category; with no rule
        // one line for the whole amount, as always. The receivable is a control account and stays one line.
        // The delivery lines were locked and read when the invoice was recorded; their products are not read again.
        PostingContext situation = PostingContext.at(invoice.getLocationId()).withOrgUnit(invoice.getOrgUnitId());
        for (SalesRequiredAccounts.Share share : requiredAccounts.split(invoice.getOrganizationId(), AccountRole.SALES_REVENUE,
                situation, invoice.getLines().stream().map(line -> new SalesRequiredAccounts.Part(
                        lockedLines.get(line.getDeliveryLineId()).getProductId(), line.getLineTotal())).toList())) {
            lines.add(new JournalLineCommand(share.account().accountId(), BigDecimal.ZERO, share.amount(), null, null, null,
                    null, description).chosenBy(share.account().ruleId()));
        }

        posting.post(new JournalCommand(invoice.getOrganizationId(), invoice.getLocationId(), invoice.getOrgUnitId(),
                invoice.getOccurredAt(), SOURCE_DOC_TYPE, invoice.getId(),
                "Sales invoice " + invoice.getInvoiceNo(), lines));
    }

    /**
     * How the invoice falls due (core plan 43, X3e): the payment term it names, split into instalments; else the customer's own
     * net days as one instalment; else one instalment with no due date - exactly what an invoice always was. The base day is the
     * invoice's date in the organization's own zone.
     */
    private List<InstalmentView> instalmentsOf(SalesInvoice invoice, BigDecimal total, UUID paymentTermId) {
        LocalDate day = invoice.getOccurredAt().atZone(organizations.timezoneOf(invoice.getOrganizationId())).toLocalDate();
        if (paymentTermId != null) {
            return paymentTerms.schedule(invoice.getOrganizationId(), paymentTermId, total, day);
        }
        Integer netDays = validation.paymentTermsDaysOf(invoice.getCustomerId());
        return List.of(new InstalmentView(netDays == null ? null : day.plusDays(netDays), total));
    }

    private SalesInvoice requireReadable(UUID id) {
        SalesInvoice invoice = invoices.findById(id)
                .orElseThrow(() -> DomainException.notFound(SALES_INVOICE_NOT_FOUND, "sales invoice", id));
        if (!authorization.has(SalesPermission.READ, ScopeRef.location(invoice.getLocationId()))) {
            audit.record("SECURITY.PERMISSION_DENIED", "SCOPE", id,
                    Map.of("permission", SalesPermission.READ.code(),
                            "scopeType", "LOCATION",
                            "principal", authorization.current().id().toString()));
            throw DomainException.notFound(SALES_INVOICE_NOT_FOUND, "sales invoice", id);
        }
        return invoice;
    }

    private String scopedKey(String idempotencyKey) {
        return authorization.current().id() + ":" + idempotencyKey;
    }

    /** Package-visible for {@code QuickSaleService} — called a second time, after a
     *  {@code CustomerReceipt} has posted, so the response it builds reflects that payment. */
    SalesInvoiceResponse toResponse(SalesInvoice invoice) {
        return toResponses(List.of(invoice)).getFirst();
    }

    /**
     * A page of invoices with one lookup per referenced type: payment status (one ledger read), the
     * delivery lines behind the invoice lines (for their products), then codes and names.
     */
    private List<SalesInvoiceResponse> toResponses(List<SalesInvoice> page) {
        Map<UUID, BigDecimal> totals = new HashMap<>();
        page.forEach(invoice -> totals.put(invoice.getId(), invoice.postedTotal()));
        Map<UUID, PaymentSummary> payments = paymentStatusReader.summarizeAll(SOURCE_DOC_TYPE, totals);

        Map<UUID, UUID> productByDeliveryLine = new HashMap<>();
        deliveryLines.findAllById(page.stream().flatMap(i -> i.getLines().stream())
                        .map(SalesInvoiceLine::getDeliveryLineId).distinct().toList())
                .forEach(line -> productByDeliveryLine.put(line.getId(), line.getProductId()));

        SalesLabels.Request request = labels.request();
        page.forEach(invoice -> request.location(invoice.getLocationId()).customer(invoice.getCustomerId()));
        productByDeliveryLine.values().forEach(request::product);
        SalesLabels.Labels names = request.resolve();
        Map<UUID, List<InstalmentView>> instalments = ledger.instalments(SOURCE_DOC_TYPE,
                page.stream().map(SalesInvoice::getId).toList());

        return page.stream().map(invoice -> {
            CustomerSummary customer = names.customer(invoice.getCustomerId());
            PaymentSummary summary = payments.get(invoice.getId());
            List<SalesInvoiceLineResponse> lines = invoice.getLines().stream()
                    .map(line -> toResponse(line, productByDeliveryLine.get(line.getDeliveryLineId()), names))
                    .toList();
            return new SalesInvoiceResponse(invoice.getId(), invoice.getOrganizationId(),
                    invoice.getLocationId(), names.location(invoice.getLocationId()).code(), invoice.getOrgUnitId(),
                    invoice.getCustomerId(),
                    customer.code(), customer.name(), invoice.getInvoiceNo(), invoice.getOccurredAt(),
                    invoice.getMemo(), invoice.getCreatedAt(), invoice.getCreatedBy(), summary.status(), summary.amountOutstanding(),
                    lines, instalments.getOrDefault(invoice.getId(), List.of()));
        }).toList();
    }

    private static SalesInvoiceLineResponse toResponse(SalesInvoiceLine line, UUID productId,
                                                       SalesLabels.Labels names) {
        ProductSummary product = names.product(productId);
        return new SalesInvoiceLineResponse(line.getId(), line.getDeliveryLineId(), productId, product.code(),
                product.name(), line.getLineNo(), line.getQuantity(), line.getUnitPrice());
    }
}
