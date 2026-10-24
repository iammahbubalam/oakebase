package com.oakebase.purchasing.internal.service;

import com.oakebase.accounting.api.command.JournalCommand;
import com.oakebase.accounting.api.command.JournalLineCommand;
import com.oakebase.accounting.api.command.PostingService;
import com.oakebase.accounting.api.query.LedgerQuery;
import com.oakebase.accounting.api.query.PaymentTermQuery;
import com.oakebase.accounting.api.view.InstalmentView;
import com.oakebase.accounting.api.type.AccountRole;
import com.oakebase.accounting.api.type.SourceDocType;
import com.oakebase.catalog.api.query.TaxCodeQuery;
import com.oakebase.catalog.api.view.ProductSummary;
import com.oakebase.catalog.api.view.TaxCodeView;
import com.oakebase.purchasing.api.type.PaymentStatus;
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
import com.oakebase.purchasing.api.type.PaidDocumentType;
import com.oakebase.purchasing.internal.domain.GoodsReceiptLine;
import com.oakebase.purchasing.internal.domain.SupplierInvoice.SupplierInvoiceLineSpec;
import com.oakebase.purchasing.internal.domain.SupplierInvoice;
import com.oakebase.purchasing.internal.domain.SupplierInvoiceLine;
import com.oakebase.purchasing.internal.permission.PurchasingPermission;
import com.oakebase.purchasing.internal.persistence.GoodsReceiptLineRepository;
import com.oakebase.purchasing.internal.persistence.GoodsReceiptRepository;
import com.oakebase.purchasing.internal.persistence.SupplierInvoiceLineRepository;
import com.oakebase.purchasing.internal.persistence.SupplierInvoiceRepository;
import com.oakebase.purchasing.internal.service.PaymentStatusReader.PaymentSummary;
import com.oakebase.purchasing.internal.service.command.RecordSupplierInvoiceCommand;
import com.oakebase.purchasing.internal.service.command.SupplierInvoiceLineCommand;
import com.oakebase.purchasing.internal.web.response.SupplierInvoiceLineResponse;
import com.oakebase.purchasing.internal.web.response.SupplierInvoiceResponse;
import com.oakebase.supplier.api.query.SupplierQuery;
import com.oakebase.supplier.api.view.SupplierSummary;
import com.oakebase.supplier.api.view.SupplierView;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static com.oakebase.purchasing.internal.error.PurchasingError.DUE_DATE_AND_TERM_AMBIGUOUS;
import static com.oakebase.purchasing.internal.error.PurchasingError.DUE_DATE_UNRESOLVABLE;
import static com.oakebase.purchasing.internal.error.PurchasingError.DUPLICATE_SUPPLIER_INVOICE_NO;
import static com.oakebase.purchasing.internal.error.PurchasingError.GRN_LINE_NOT_FOUND;
import static com.oakebase.purchasing.internal.error.PurchasingError.GRN_LINE_NOT_INVOICEABLE;
import static com.oakebase.purchasing.internal.error.PurchasingError.PRICE_INCLUSIVE_TAX_NOT_SUPPORTED;
import static com.oakebase.purchasing.internal.error.PurchasingError.SUPPLIER_INVOICE_NOT_FOUND;
import static com.oakebase.purchasing.internal.error.PurchasingError.TAX_CODE_INACTIVE;
import static com.oakebase.purchasing.internal.error.PurchasingError.VAT_REQUIRES_SUPPLIER_BIN;

/**
 * The transaction boundary for {@link SupplierInvoice} — locks every referenced
 * {@code GoodsReceiptLine} (the same lock {@code GoodsReceiptLineRepository.findForUpdate}'s own
 * javadoc names as closing the double-billing race proven live in plan 12's design review), builds
 * the aggregate (which validates cost-match and remaining-quantity itself), then posts
 * {@code Dr GRNI, Dr VAT Input / Cr AP_CONTROL} (spec §9.6).
 *
 * <p>VAT is gated on the supplier holding a BIN (Bangladesh input-VAT recoverability, spec §9.7's
 * "Why"): a line naming a tax code for an unregistered supplier is refused outright rather than
 * silently posted with no VAT, which the design review judged more dangerous — a silently dropped
 * tax line looks identical to a correctly-VAT-exempt one until someone reconciles it by hand.
 */
@Service
@Transactional(readOnly = true)
public class SupplierInvoiceService {

    private static final int MONEY_SCALE = 4;

    private final SupplierInvoiceRepository invoices;
    private final SupplierInvoiceLineRepository invoiceLines;
    private final GoodsReceiptRepository goodsReceipts;
    private final GoodsReceiptLineRepository goodsReceiptLines;
    private final SupplierQuery suppliers;
    private final TaxCodeQuery taxCodes;
    private final PurchasingValidation validation;
    private final RequiredAccounts requiredAccounts;
    private final PaymentStatusReader paymentStatusReader;
    private final PostingService posting;
    private final SequenceService sequences;
    private final AuthorizationService authorization;
    private final AuditLog audit;
    private final IdempotencyGuard idempotency;
    private final PurchasingMetrics metrics;
    private final PurchasingLabels labels;
    private final PaymentTermQuery paymentTerms;
    private final LedgerQuery ledger;
    private final JdbcTemplate jdbc;

    SupplierInvoiceService(SupplierInvoiceRepository invoices, SupplierInvoiceLineRepository invoiceLines,
                          GoodsReceiptRepository goodsReceipts, GoodsReceiptLineRepository goodsReceiptLines,
                          SupplierQuery suppliers, TaxCodeQuery taxCodes, PurchasingValidation validation,
                          RequiredAccounts requiredAccounts, PaymentStatusReader paymentStatusReader,
                          PostingService posting, SequenceService sequences,
                          AuthorizationService authorization, AuditLog audit,
                          IdempotencyGuard idempotency, PurchasingMetrics metrics,
                       PurchasingLabels labels, JdbcTemplate jdbc, PaymentTermQuery paymentTerms, LedgerQuery ledger) {
        this.paymentTerms = paymentTerms;
        this.ledger = ledger;
        this.labels = labels;
        this.jdbc = jdbc;
        this.invoices = invoices;
        this.invoiceLines = invoiceLines;
        this.goodsReceipts = goodsReceipts;
        this.goodsReceiptLines = goodsReceiptLines;
        this.suppliers = suppliers;
        this.taxCodes = taxCodes;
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
    public IdempotentResult<SupplierInvoiceResponse> record(String idempotencyKey,
                                                            RecordSupplierInvoiceCommand command) {
        return idempotency.execute("purchasing.supplierInvoice.record", scopedKey(idempotencyKey),
                command, 201, SupplierInvoiceResponse.class, () -> doRecord(command));
    }

    private SupplierInvoiceResponse doRecord(RecordSupplierInvoiceCommand command) {
        authorization.require(PurchasingPermission.INVOICE, ScopeRef.organization(command.organizationId()));
        validation.requireActiveSupplierInOrg(command.supplierId(), command.organizationId());
        SupplierView supplier = suppliers.findById(command.supplierId())
                .orElseThrow(() -> new IllegalStateException(
                        "supplier " + command.supplierId() + " vanished between validate and load"));

        if (command.paymentTermId() != null && command.dueDate() != null) {
            throw new DomainException(DUE_DATE_AND_TERM_AMBIGUOUS,
                    "name the due date or a payment term, not both");
        }
        // A term fixes the dates of its own instalments; the invoice's one recorded due date is then the last of them.
        LocalDate dueDate = command.paymentTermId() != null
                ? paymentTerms.lastDueOn(command.organizationId(), command.paymentTermId(), command.invoiceDate())
                : resolveDueDate(command, supplier);
        boolean vatEligible = supplier.bin() != null && !supplier.bin().isBlank();

        // Every referenced GRN line is locked exactly once, in id order — sorted so two concurrent
        // invoices naming the same two lines in opposite orders cannot deadlock (proven live: an
        // unsorted lock loop deadlocks under real concurrent load, aborting one side with an opaque
        // 500 instead of a domain error). A caller-supplied order would also let two lines in the
        // SAME request both name the same GRN line and each see a stale, pre-request "alreadyBilled"
        // total — proven live to double-bill a single receipt inside one HTTP call, the identical
        // bypass class PurchaseOrder.recordReceipt already closes on the receiving side. billedSoFar
        // tracks what THIS request has already committed to each GRN line, on top of what previous
        // requests billed, so a second line targeting an already-claimed line in the same invoice
        // sees the true remaining balance.
        List<UUID> distinctLineIds = command.lines().stream()
                .map(SupplierInvoiceLineCommand::goodsReceiptLineId).distinct().sorted().toList();
        Map<UUID, GoodsReceiptLine> lockedLines = new LinkedHashMap<>();
        for (UUID grnLineId : distinctLineIds) {
            GoodsReceiptLine grnLine = goodsReceiptLines.findForUpdate(grnLineId)
                    .orElseThrow(() -> DomainException.notFound(GRN_LINE_NOT_FOUND, "goods receipt line",
                            grnLineId));
            UUID grnSupplierId = goodsReceipts.findSupplierIdById(grnLine.getGoodsReceiptId())
                    .orElseThrow(() -> new IllegalStateException(
                            "goods receipt line " + grnLine.getId() + " has no parent receipt"));
            if (!grnSupplierId.equals(command.supplierId())) {
                // Same code a genuinely nonexistent id gets (rule 16) — a real GRN line belonging to
                // a receipt from a different supplier must not be distinguishable from one that
                // simply isn't there.
                throw DomainException.notFound(GRN_LINE_NOT_FOUND, "goods receipt line", grnLineId);
            }
            // Neither half of a reversal pair may be billed (the mirror of sales' rule, found by the
            // 21f probe: a reversed receipt could still be invoiced, posting AP for returned goods).
            UUID receiptId = grnLine.getGoodsReceiptId();
            boolean isReversal = goodsReceipts.findById(receiptId).map(r -> r.getReversalOfId() != null).orElse(false);
            if (isReversal || goodsReceipts.existsByReversalOfId(receiptId)) {
                throw new DomainException(GRN_LINE_NOT_INVOICEABLE,
                        "goods receipt line " + grnLineId + "'s receipt has been reversed, or is itself a "
                                + "reversal, and cannot be billed");
            }
            lockedLines.put(grnLineId, grnLine);
        }

        Map<UUID, BigDecimal> billedSoFar = new LinkedHashMap<>();
        List<SupplierInvoiceLineSpec> specs = new ArrayList<>();
        for (SupplierInvoiceLineCommand line : command.lines()) {
            GoodsReceiptLine grnLine = lockedLines.get(line.goodsReceiptLineId());
            BigDecimal alreadyBilled = invoiceLines.sumQuantityByGoodsReceiptLineId(grnLine.getId())
                    .add(billedSoFar.getOrDefault(grnLine.getId(), BigDecimal.ZERO));

            UUID taxCodeId = line.taxCodeId();
            BigDecimal taxRate = BigDecimal.ZERO;
            boolean priceInclusive = false;
            if (taxCodeId != null) {
                if (!vatEligible) {
                    throw new DomainException(VAT_REQUIRES_SUPPLIER_BIN,
                            "supplier " + command.supplierId() + " has no BIN on file");
                }
                if (!taxCodes.existsAndActive(taxCodeId)) {
                    throw DomainException.conflict(TAX_CODE_INACTIVE,
                            "tax code " + taxCodeId + " does not exist or is archived",
                            Map.of("taxCodeId", taxCodeId.toString()));
                }
                TaxCodeView taxCode = taxCodes.findById(taxCodeId)
                        .orElseThrow(() -> new IllegalStateException(
                                "tax code " + taxCodeId + " vanished after existsAndActive check"));
                if (taxCode.priceInclusive()) {
                    // SupplierInvoice.record always computes tax as netAmount * rate / 100 — correct
                    // only when unitCost is already net of VAT. A price-inclusive tax code's unit
                    // cost has VAT folded in, so that arithmetic would post the full gross amount to
                    // GRNI *and* add VAT on top of it, over-stating GRNI/AP and VAT input by the tax
                    // amount every time. Refused rather than silently mis-posted.
                    throw DomainException.conflict(PRICE_INCLUSIVE_TAX_NOT_SUPPORTED,
                            "tax code " + taxCodeId + " is price-inclusive, which this module cannot "
                                    + "post correctly yet — use an exclusive tax code, or omit the "
                                    + "tax code and record the VAT via a manual adjusting entry",
                            Map.of("taxCodeId", taxCodeId.toString()));
                }
                taxRate = taxCode.rate();
                priceInclusive = taxCode.priceInclusive();
            }

            specs.add(new SupplierInvoiceLineSpec(grnLine.getId(), line.quantity(), line.unitCost(),
                    taxCodeId, taxRate, priceInclusive, grnLine.getQuantity(), grnLine.getUnitCost(),
                    alreadyBilled));
            billedSoFar.merge(grnLine.getId(), line.quantity(), BigDecimal::add);
        }

        String invoiceNo = sequences.next(SequenceRef.of(command.organizationId(), "SUPPLIER_INVOICE", "INV-"));
        SupplierInvoice invoice = SupplierInvoice.record(command.organizationId(),
                command.supplierId(), invoiceNo, command.supplierInvoiceNo(), command.invoiceDate(),
                dueDate, command.occurredAt(), command.memo(), authorization.current().id(), specs);

        SupplierInvoice saved;
        try {
            saved = invoices.saveAndFlush(invoice);
        } catch (DataIntegrityViolationException e) {
            String message = e.getMostSpecificCause().getMessage();
            if (message != null && message.contains("supplier_invoice_supplier_no_unique")) {
                throw DomainException.conflict(DUPLICATE_SUPPLIER_INVOICE_NO,
                        "supplier " + command.supplierId() + " already has an invoice numbered "
                                + command.supplierInvoiceNo(),
                        Map.of("supplierInvoiceNo", command.supplierInvoiceNo()));
            }
            throw e;
        }

        postSupplierInvoiceJournalEntry(saved, command.paymentTermId());
        metrics.documentPosted("supplier_invoice");
        return toResponse(saved);
    }

    // ---------------------------------------------------------------- queries

    public SupplierInvoiceResponse getById(UUID id) {
        return toResponse(requireReadable(id));
    }

    /**
     * The organization's supplier invoices, each with its live payment status, newest first by {@code (occurred_at, id)} (core plan 18e). Out of
     * scope reads as an empty page, indistinguishable from "none yet" (rule 16); {@code from}/{@code to}
     * inclusive.
     */
    @Transactional(readOnly = true)
    public CursorPage<SupplierInvoiceResponse> list(UUID organizationId, UUID supplierId, Instant from, Instant to,
                                   Set<PaymentStatus> paymentStatus, String q, String cursor, int limit) {
        if (!authorization.has(PurchasingPermission.READ, ScopeRef.organization(organizationId))) {
            return CursorPage.empty();
        }
        int size = Cursor.limit(limit);
        if (paymentStatus != null && !paymentStatus.isEmpty()) {
            // Payment status lives in the ledger, so rows are read in chunks and filtered (core plan 21e).
            DocumentKeyset.Filtered filtered = DocumentKeyset.pageKeeping(jdbc, "purchasing.supplier_invoice", organizationId,
                    DocumentKeyset.and(DocumentKeyset.filters("supplier_id", supplierId), DocumentKeyset.containing(q, "invoice_no", "supplier_invoice_no")), from, to, cursor, LIST_TAG, size,
                    chunk -> withStatus(chunk, paymentStatus));
            return respond(filtered.rows(), filtered.nextCursor());
        }
        List<DocumentKeyset.Row> rows = DocumentKeyset.page(jdbc, "purchasing.supplier_invoice", organizationId,
                DocumentKeyset.and(DocumentKeyset.filters("supplier_id", supplierId), DocumentKeyset.containing(q, "invoice_no", "supplier_invoice_no")), from, to, DocumentKeyset.after(cursor, LIST_TAG), size);
        List<DocumentKeyset.Row> kept = rows.size() > size ? rows.subList(0, size) : rows;
        return respond(kept, rows.size() > size ? DocumentKeyset.next(LIST_TAG, kept.getLast()) : null);
    }

    private CursorPage<SupplierInvoiceResponse> respond(List<DocumentKeyset.Row> kept, String nextCursor) {
        List<SupplierInvoice> documents = invoices.findAllWithLinesByIdIn(kept.stream().map(DocumentKeyset.Row::id).toList());
        Map<UUID, SupplierInvoice> byId = new HashMap<>();
        documents.forEach(d -> byId.put(d.getId(), d));
        return new CursorPage<>(toResponses(kept.stream().map(r -> byId.get(r.id())).toList()), nextCursor);
    }

    /** The rows of one chunk whose live payment status is among {@code wanted} — one ledger read. */
    private List<DocumentKeyset.Row> withStatus(List<DocumentKeyset.Row> chunk, Set<PaymentStatus> wanted) {
        Map<UUID, SupplierInvoice> byId = new HashMap<>();
        invoices.findAllWithLinesByIdIn(chunk.stream().map(DocumentKeyset.Row::id).toList())
                .forEach(d -> byId.put(d.getId(), d));
        Map<UUID, BigDecimal> totals = new HashMap<>();
        byId.values().forEach(d -> totals.put(d.getId(),
                d.netTotal().add(d.taxTotal()).setScale(MONEY_SCALE, RoundingMode.HALF_UP)));
        Map<UUID, PaymentSummary> payments = paymentStatusReader.summarizeAll(PaidDocumentType.SUPPLIER_INVOICE, totals);
        return chunk.stream().filter(r -> wanted.contains(payments.get(r.id()).status())).toList();
    }

    private static final String LIST_TAG = "supplier-invoices";


    // ---------------------------------------------------------------- helpers

    private LocalDate resolveDueDate(RecordSupplierInvoiceCommand command, SupplierView supplier) {
        if (command.dueDate() != null) {
            return command.dueDate();
        }
        if (supplier.paymentTermsDays() == null) {
            throw DomainException.conflict(DUE_DATE_UNRESOLVABLE,
                    "no due date given and supplier " + supplier.id() + " has no payment terms configured");
        }
        return command.invoiceDate().plusDays(supplier.paymentTermsDays());
    }

    /** Dr GRNI (clears exactly what this invoice matches), Dr VAT Input per distinct account a
     *  line's tax code maps to (rarely more than one, but never assumed to be exactly one — a
     *  reduced-rate and a standard-rate tax code are free to route to different accounts) / Cr AP
     *  Control, tagged with the supplier (spec §9.5/§9.6). */
    private void postSupplierInvoiceJournalEntry(SupplierInvoice invoice, UUID paymentTermId) {
        UUID grniAccount = requiredAccounts.require(invoice.getOrganizationId(), AccountRole.GRNI);
        UUID apAccount = requiredAccounts.require(invoice.getOrganizationId(), AccountRole.AP_CONTROL);

        Map<UUID, BigDecimal> vatByInputAccount = new LinkedHashMap<>();
        for (SupplierInvoiceLine line : invoice.getLines()) {
            if (line.getTaxCodeId() == null || line.getTaxAmount().signum() == 0) {
                continue;
            }
            TaxCodeView taxCode = taxCodes.findById(line.getTaxCodeId())
                    .orElseThrow(() -> new IllegalStateException(
                            "tax code " + line.getTaxCodeId() + " vanished after being snapshotted"));
            vatByInputAccount.merge(taxCode.inputAccountId(), line.getTaxAmount(), BigDecimal::add);
        }

        BigDecimal netTotal = invoice.netTotal().setScale(MONEY_SCALE, RoundingMode.HALF_UP);
        BigDecimal taxTotal = invoice.taxTotal().setScale(MONEY_SCALE, RoundingMode.HALF_UP);
        BigDecimal grossTotal = netTotal.add(taxTotal);

        List<JournalLineCommand> lines = new ArrayList<>();
        lines.add(new JournalLineCommand(grniAccount, netTotal, BigDecimal.ZERO, null, null, null, null, "Supplier invoice " + invoice.getInvoiceNo()));
        for (Map.Entry<UUID, BigDecimal> entry : vatByInputAccount.entrySet()) {
            lines.add(new JournalLineCommand(entry.getKey(), entry.getValue(), BigDecimal.ZERO, null,
                    null, null, null, "VAT input — supplier invoice " + invoice.getInvoiceNo()));
        }
        // The payable: one line falling due on the invoice's due date, or one per instalment of its payment term - in due
        // order, so a payment settles the earliest first (the engine matches in line order).
        List<InstalmentView> instalments = paymentTermId == null
                ? List.of(new InstalmentView(invoice.getDueDate(), grossTotal))
                : paymentTerms.schedule(invoice.getOrganizationId(), paymentTermId, grossTotal, invoice.getInvoiceDate());
        for (InstalmentView instalment : instalments) {
            lines.add(new JournalLineCommand(apAccount, BigDecimal.ZERO, instalment.amount(), null,
                    invoice.getSupplierId(), null, null, "Supplier invoice " + invoice.getInvoiceNo())
                    .fallingDueOn(instalment.dueOn()));
        }

        posting.post(new JournalCommand(invoice.getOrganizationId(), null, null,
                invoice.getOccurredAt(), SourceDocType.SUPPLIER_INVOICE, invoice.getId(),
                "Supplier invoice " + invoice.getInvoiceNo(), lines));
    }

    private SupplierInvoice requireReadable(UUID id) {
        SupplierInvoice invoice = invoices.findById(id)
                .orElseThrow(() -> DomainException.notFound(SUPPLIER_INVOICE_NOT_FOUND, "supplier invoice", id));
        if (!authorization.has(PurchasingPermission.READ, ScopeRef.organization(invoice.getOrganizationId()))) {
            audit.record("SECURITY.PERMISSION_DENIED", "SCOPE", id,
                    Map.of("permission", PurchasingPermission.READ.code(),
                            "scopeType", "ORGANIZATION",
                            "principal", authorization.current().id().toString()));
            throw DomainException.notFound(SUPPLIER_INVOICE_NOT_FOUND, "supplier invoice", id);
        }
        return invoice;
    }

    private String scopedKey(String idempotencyKey) {
        return authorization.current().id() + ":" + idempotencyKey;
    }

    private SupplierInvoiceResponse toResponse(SupplierInvoice invoice) {
        return toResponses(List.of(invoice)).getFirst();
    }

    /**
     * A page with one lookup per referenced type: payment status (one ledger read), the goods-receipt
     * lines behind the invoice lines (for their products), then codes and names.
     */
    private List<SupplierInvoiceResponse> toResponses(List<SupplierInvoice> page) {
        Map<UUID, BigDecimal> totals = new HashMap<>();
        page.forEach(invoice -> totals.put(invoice.getId(),
                invoice.netTotal().add(invoice.taxTotal()).setScale(MONEY_SCALE, RoundingMode.HALF_UP)));
        Map<UUID, PaymentSummary> payments = paymentStatusReader.summarizeAll(PaidDocumentType.SUPPLIER_INVOICE, totals);

        Map<UUID, UUID> productByReceiptLine = new HashMap<>();
        goodsReceiptLines.findAllById(page.stream().flatMap(i -> i.getLines().stream())
                        .map(SupplierInvoiceLine::getGoodsReceiptLineId).distinct().toList())
                .forEach(line -> productByReceiptLine.put(line.getId(), line.getProductId()));

        PurchasingLabels.Request request = labels.request();
        page.forEach(invoice -> request.supplier(invoice.getSupplierId()));
        productByReceiptLine.values().forEach(request::product);
        PurchasingLabels.Labels names = request.resolve();
        Map<UUID, List<InstalmentView>> instalments = ledger.instalments(SourceDocType.SUPPLIER_INVOICE,
                page.stream().map(SupplierInvoice::getId).toList());

        return page.stream().map(invoice -> {
            SupplierSummary supplier = names.supplier(invoice.getSupplierId());
            PaymentSummary summary = payments.get(invoice.getId());
            List<SupplierInvoiceLineResponse> lines = invoice.getLines().stream().map(line -> {
                UUID productId = productByReceiptLine.get(line.getGoodsReceiptLineId());
                ProductSummary product = names.product(productId);
                return new SupplierInvoiceLineResponse(line.getId(), line.getGoodsReceiptLineId(), productId,
                        product.code(), product.name(), line.getLineNo(), line.getQuantity(), line.getUnitCost(),
                        line.getTaxCodeId(), line.getTaxRate(), line.isPriceInclusive(), line.getTaxAmount());
            }).toList();
            return new SupplierInvoiceResponse(invoice.getId(), invoice.getOrganizationId(),
                    invoice.getSupplierId(),
                    supplier.code(), supplier.name(), invoice.getInvoiceNo(), invoice.getSupplierInvoiceNo(),
                    invoice.getInvoiceDate(), invoice.getDueDate(), invoice.getOccurredAt(), invoice.getMemo(),
                    invoice.getCreatedAt(), invoice.getCreatedBy(), summary.status(), summary.amountOutstanding(), lines,
                    instalments.getOrDefault(invoice.getId(), List.of()));
        }).toList();
    }
}
