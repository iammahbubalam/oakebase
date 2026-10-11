package com.oakebase.purchasing.internal.service;

import com.oakebase.accounting.api.command.JournalCommand;
import com.oakebase.accounting.api.command.JournalLineCommand;
import com.oakebase.accounting.api.command.PostingService;
import com.oakebase.accounting.api.query.LedgerQuery;
import com.oakebase.accounting.api.type.AccountRole;
import com.oakebase.accounting.api.type.SourceDocType;
import com.oakebase.accounting.api.view.JournalEntryView;
import com.oakebase.catalog.api.query.ProductQuery;
import com.oakebase.catalog.api.query.UomConverter;
import com.oakebase.catalog.api.view.ConvertedLine;
import com.oakebase.catalog.api.view.ProductSummary;
import com.oakebase.inventory.api.command.BatchCommand;
import com.oakebase.inventory.api.command.PostMovementCommand;
import com.oakebase.inventory.api.command.StockLedger;
import com.oakebase.inventory.api.type.MovementType;
import com.oakebase.inventory.api.view.BatchView;
import com.oakebase.organization.api.query.OrganizationQuery;
import com.oakebase.platform.api.audit.AuditLog;
import com.oakebase.purchasing.api.type.InvoiceStatus;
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
import com.oakebase.purchasing.internal.domain.GoodsReceipt;
import com.oakebase.purchasing.internal.domain.GoodsReceiptLine;
import com.oakebase.purchasing.internal.domain.PurchaseOrder;
import com.oakebase.purchasing.internal.domain.PurchaseOrderLine;
import com.oakebase.purchasing.internal.permission.PurchasingPermission;
import com.oakebase.purchasing.internal.persistence.GoodsReceiptRepository;
import com.oakebase.purchasing.internal.persistence.SupplierInvoiceLineRepository;
import com.oakebase.purchasing.internal.service.command.GoodsReceiptLineCommand;
import com.oakebase.purchasing.internal.service.command.ReceiveGoodsCommand;
import com.oakebase.purchasing.internal.web.response.GoodsReceiptLineResponse;
import com.oakebase.purchasing.internal.web.response.GoodsReceiptResponse;
import com.oakebase.supplier.api.view.SupplierSummary;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static com.oakebase.purchasing.internal.error.PurchasingError.GOODS_RECEIPT_ALREADY_INVOICED;
import static com.oakebase.purchasing.internal.error.PurchasingError.GOODS_RECEIPT_ALREADY_REVERSED;
import static com.oakebase.purchasing.internal.error.PurchasingError.GRN_NOT_FOUND;
import static com.oakebase.purchasing.internal.error.PurchasingError.PO_LINE_NOT_FOUND;
import static com.oakebase.purchasing.internal.error.PurchasingError.PURCHASE_ORDER_NOT_FOUND;
import static com.oakebase.purchasing.internal.error.PurchasingError.WAREHOUSE_NOT_FOUND;

/**
 * The transaction boundary for {@link GoodsReceipt} — one command, one transaction, spanning three
 * modules by necessity (rule 5): lock the {@link PurchaseOrder}, post the stock movements, post the
 * {@code Dr Inventory / Cr GRNI} journal entry. Any failure anywhere in that chain rolls back all
 * of it; there is no partial receipt.
 *
 * <p>{@code RECEIVE} is checked at the receiving <strong>warehouse</strong>, not the PO's
 * organization (see {@link PurchasingPermission}'s own javadoc) — but
 * {@link PurchasingValidation#requireActiveWarehouseInOrg} still confirms that warehouse genuinely
 * belongs to the locked PO's own organization first, which is what makes a storekeeper's warehouse
 * grant unable to receive against another organization's purchase order even though the two checks
 * are against different scope types.
 */
@Service
@Transactional(readOnly = true)
public class GoodsReceiptService {

    private static final int MONEY_SCALE = 4;

    private final GoodsReceiptRepository goodsReceipts;
    private final PurchaseOrderService purchaseOrders;
    private final PurchasingValidation validation;
    private final ProductQuery products;
    private final UomConverter uomConverter;
    private final BatchCommand batches;
    private final OrganizationQuery organizations;
    private final StockLedger stockLedger;
    private final PostingService posting;
    private final LedgerQuery ledger;
    private final RequiredAccounts requiredAccounts;
    private final SupplierInvoiceLineRepository invoiceLines;
    private final SequenceService sequences;
    private final AuthorizationService authorization;
    private final AuditLog audit;
    private final IdempotencyGuard idempotency;
    private final PurchasingMetrics metrics;
    private final PurchasingLabels labels;
    private final JdbcTemplate jdbc;

    GoodsReceiptService(GoodsReceiptRepository goodsReceipts, PurchaseOrderService purchaseOrders,
                       PurchasingValidation validation, ProductQuery products,
                       UomConverter uomConverter, BatchCommand batches,
                       OrganizationQuery organizations, StockLedger stockLedger,
                       PostingService posting, LedgerQuery ledger, RequiredAccounts requiredAccounts,
                       SupplierInvoiceLineRepository invoiceLines, SequenceService sequences,
                       AuthorizationService authorization, AuditLog audit,
                       IdempotencyGuard idempotency, PurchasingMetrics metrics,
                       PurchasingLabels labels, JdbcTemplate jdbc) {
        this.labels = labels;
        this.jdbc = jdbc;
        this.goodsReceipts = goodsReceipts;
        this.purchaseOrders = purchaseOrders;
        this.validation = validation;
        this.products = products;
        this.uomConverter = uomConverter;
        this.batches = batches;
        this.organizations = organizations;
        this.stockLedger = stockLedger;
        this.posting = posting;
        this.ledger = ledger;
        this.requiredAccounts = requiredAccounts;
        this.invoiceLines = invoiceLines;
        this.sequences = sequences;
        this.authorization = authorization;
        this.audit = audit;
        this.idempotency = idempotency;
        this.metrics = metrics;
    }

    // ---------------------------------------------------------------- commands

    @Transactional
    public IdempotentResult<GoodsReceiptResponse> receive(String idempotencyKey,
                                                          ReceiveGoodsCommand command) {
        return idempotency.execute("purchasing.goodsReceipt.receive", scopedKey(idempotencyKey),
                command, 201, GoodsReceiptResponse.class, () -> doReceive(command));
    }

    private GoodsReceiptResponse doReceive(ReceiveGoodsCommand command) {
        PurchaseOrder order = purchaseOrders.lockForReceipt(command.purchaseOrderId());
        UUID organizationId = order.getOrganizationId();
        // Confirmed visible (404, not 403, if not — rule 16) before anything about this PO —
        // including whether it belongs to the caller's own warehouse's organization — is revealed.
        // Without this, a caller holding RECEIVE at their own warehouse could probe any purchase
        // order id and learn from WAREHOUSE_INACTIVE (a 409, distinct from PURCHASE_ORDER_NOT_FOUND's
        // 404) that it exists in some other organization — the exact oracle rule 16 forbids, and the
        // same defect class WarehouseService.requireRead and InventoryService.requireWarehouseReadable
        // already found and fixed elsewhere in this codebase.
        if (!purchaseOrders.canRead(organizationId)) {
            audit.record("SECURITY.PERMISSION_DENIED", "SCOPE", command.purchaseOrderId(),
                    Map.of("permission", PurchasingPermission.READ.code(),
                            "scopeType", "ORGANIZATION",
                            "principal", authorization.current().id().toString()));
            throw DomainException.notFound(PURCHASE_ORDER_NOT_FOUND, "purchase order",
                    command.purchaseOrderId());
        }
        validation.requireActiveWarehouseInOrg(command.warehouseId(), organizationId);
        requireWarehouseReceivable(command.warehouseId());

        ZoneId zone = organizations.timezoneOf(organizationId);
        LocalDate occurredOn = command.occurredAt().atZone(zone).toLocalDate();

        List<GoodsReceipt.GoodsReceiptLineSpec> specs = new ArrayList<>();
        List<PurchaseOrder.ReceiptLine> receiptLines = new ArrayList<>();
        for (GoodsReceiptLineCommand line : command.lines()) {
            PurchaseOrderLine poLine = requireLine(order, line.purchaseOrderLineId());
            UUID productId = poLine.getProductId();
            validation.requireActiveProductInOrg(productId, organizationId);
            UUID baseUom = products.baseUomOf(productId)
                    .orElseThrow(() -> new IllegalStateException(
                            "product " + productId + " has no base unit"));
            ConvertedLine converted = uomConverter.convert(productId, line.quantity(), line.unitCost(),
                    line.uomId(), baseUom);

            UUID batchId = null;
            if (products.isBatchTracked(productId)) {
                String batchNo = line.batchNo() != null ? line.batchNo()
                        : "LOT-" + occurredOn.format(DateTimeFormatter.BASIC_ISO_DATE);
                LocalDate manufacturedOn = line.manufacturedOn() != null ? line.manufacturedOn() : occurredOn;
                BatchView batch = batches.createIfAbsent(productId, batchNo, manufacturedOn,
                        line.expiresOn());
                batchId = batch.id();
            }

            specs.add(new GoodsReceipt.GoodsReceiptLineSpec(poLine.getId(), productId, line.uomId(),
                    batchId, converted.quantity(), converted.unitCost()));
            receiptLines.add(new PurchaseOrder.ReceiptLine(poLine.getId(), converted.quantity()));
        }

        // Validated and applied against the locked PO before anything is written — an OVER_RECEIPT
        // must leave no GRN, no stock movement and no journal entry behind.
        order.recordReceipt(receiptLines);
        purchaseOrders.save(order);

        String grnNo = sequences.next(SequenceRef.of(organizationId, "GOODS_RECEIPT", "GRN-"));
        GoodsReceipt receipt = GoodsReceipt.receive(organizationId, order.getBranchId(),
                command.warehouseId(), order.getSupplierId(), order.getId(), grnNo,
                command.occurredAt(), command.memo(), authorization.current().id(), specs);
        receipt = goodsReceipts.saveAndFlush(receipt);

        // Sorted by (productId, batchId), not request/line order — module-auditor/
        // definition-of-done-auditor, sixth pass: request order can deadlock against a concurrent
        // sales confirm/delivery locking stock_balance rows in (productId, batchId) order, the
        // convention sales settled on over rounds 3-5. Same fix as DirectPurchaseService's own
        // receive loop.
        List<GoodsReceiptLine> lockOrderedForReceipt = receipt.getLines().stream()
                .sorted(Comparator.comparing(GoodsReceiptLine::getProductId)
                        .thenComparing(GoodsReceiptService::resolvedBatchId,
                                Comparator.nullsFirst(Comparator.naturalOrder())))
                .toList();
        for (GoodsReceiptLine line : lockOrderedForReceipt) {
            stockLedger.post(new PostMovementCommand(receipt.getWarehouseId(), line.getProductId(),
                    resolvedBatchId(line), line.getQuantity(), line.getUnitCost(),
                    MovementType.RECEIPT, "GRN", receipt.getId(), receipt.getOccurredAt()));
        }

        postGrnJournalEntry(receipt);
        metrics.documentPosted("goods_receipt");
        return toResponse(receipt);
    }

    @Transactional
    public IdempotentResult<GoodsReceiptResponse> reverse(String idempotencyKey, UUID id, Instant occurredAt) {
        return idempotency.execute("purchasing.goodsReceipt.reverse", scopedKey(idempotencyKey),
                Map.of("id", id.toString(), "occurredAt", occurredAt.toString()),
                201, GoodsReceiptResponse.class, () -> doReverse(id, occurredAt));
    }

    private GoodsReceiptResponse doReverse(UUID id, Instant occurredAt) {
        GoodsReceipt original = requireReadableGrn(id);
        authorization.require(PurchasingPermission.RECEIVE, ScopeRef.warehouse(original.getWarehouseId()));
        if (goodsReceipts.existsByReversalOfId(id)) {
            throw alreadyReversed(original);
        }
        // A line already billed on a supplier invoice must not be reversible — doing so would issue
        // the stock back out and give the PO its capacity back while the invoice's own Dr GRNI / Cr AP
        // entry keeps standing, leaving GRNI and accounts payable permanently non-zero for goods that
        // no longer exist. Correcting an invoiced receipt is a manual adjusting entry, not this.
        boolean anyLineInvoiced = original.getLines().stream()
                .anyMatch(line -> invoiceLines.sumQuantityByGoodsReceiptLineId(line.getId()).signum() > 0);
        if (anyLineInvoiced) {
            throw new DomainException(GOODS_RECEIPT_ALREADY_INVOICED,
                    "goods receipt " + original.getGrnNo() + " has at least one line already billed "
                            + "on a supplier invoice");
        }

        PurchaseOrder order = purchaseOrders.lockForReceipt(original.getPurchaseOrderId());
        List<PurchaseOrder.ReceiptLine> reversedLines = original.getLines().stream()
                .map(l -> new PurchaseOrder.ReceiptLine(l.getPurchaseOrderLineId(), l.getQuantity()))
                .toList();
        order.recordReversal(reversedLines);
        purchaseOrders.save(order);

        String grnNo = sequences.next(SequenceRef.of(original.getOrganizationId(), "GOODS_RECEIPT", "GRN-"));
        GoodsReceipt mirror = original.reverse(grnNo, occurredAt,
                "Reversal of " + original.getGrnNo(), authorization.current().id());

        GoodsReceipt saved;
        try {
            saved = goodsReceipts.saveAndFlush(mirror);
        } catch (DataIntegrityViolationException e) {
            // existsByReversalOfId above is read-then-write with no lock; two concurrent reverses of
            // the same receipt can both pass it. goods_receipt_reversal_once_idx is the database
            // twin — translate the loser's generic constraint violation into ALREADY_REVERSED,
            // mirroring PostingServiceImpl.reverse's identical race on journal_entry_reversal_once_idx.
            String message = e.getMostSpecificCause().getMessage();
            if (message != null && message.contains("goods_receipt_reversal_once_idx")) {
                throw alreadyReversed(original);
            }
            throw e;
        }

        // Sorted by (productId, batchId), same reasoning as the receive loop above.
        List<GoodsReceiptLine> lockOrderedForReversal = saved.getLines().stream()
                .sorted(Comparator.comparing(GoodsReceiptLine::getProductId)
                        .thenComparing(GoodsReceiptService::resolvedBatchId,
                                Comparator.nullsFirst(Comparator.naturalOrder())))
                .toList();
        for (GoodsReceiptLine line : lockOrderedForReversal) {
            stockLedger.reverseReceipt(new PostMovementCommand(saved.getWarehouseId(), line.getProductId(),
                    resolvedBatchId(line), line.getQuantity(), line.getUnitCost(), MovementType.ISSUE,
                    "GRN", saved.getId(), saved.getOccurredAt()));
        }

        JournalEntryView originalEntry = ledger.entriesForDocument(SourceDocType.GRN, original.getId())
                .stream()
                .findFirst()
                .orElseThrow(() -> new IllegalStateException(
                        "goods receipt " + original.getGrnNo() + " has no journal entry to reverse"));
        posting.reverse(originalEntry.id(), occurredAt);

        metrics.documentPosted("goods_receipt_reversal");
        return toResponse(saved);
    }

    // ---------------------------------------------------------------- queries

    public GoodsReceiptResponse getById(UUID id) {
        return toResponse(requireReadableGrn(id));
    }

    /**
     * The organization's goods receipts (reversals included, with their {@code reversalOfId}), newest first by {@code (occurred_at, id)} (core plan 18e). Out of
     * scope reads as an empty page, indistinguishable from "none yet" (rule 16); {@code from}/{@code to}
     * inclusive.
     */
    @Transactional(readOnly = true)
    public CursorPage<GoodsReceiptResponse> list(UUID organizationId, UUID branchId, UUID warehouseId, UUID supplierId,
                                   UUID purchaseOrderId, Instant from, Instant to,
                                   Set<InvoiceStatus> invoiceStatus, String cursor, int limit) {
        // With warehouseId, READ there is enough (core plan 19f.3); without it, the organization's.
        ScopeRef scope = warehouseId == null ? ScopeRef.organization(organizationId) : ScopeRef.warehouse(warehouseId);
        if (!authorization.has(PurchasingPermission.READ, scope)) {
            return CursorPage.empty();
        }
        int size = Cursor.limit(limit);
        List<DocumentKeyset.Row> rows = DocumentKeyset.page(jdbc, "purchasing.goods_receipt", organizationId,
                filters(branchId, warehouseId, supplierId, purchaseOrderId, invoiceStatus), from, to, DocumentKeyset.after(cursor, LIST_TAG), size);
        List<DocumentKeyset.Row> kept = rows.size() > size ? rows.subList(0, size) : rows;
        Map<UUID, GoodsReceipt> byId = new HashMap<>();
        goodsReceipts.findAllWithLinesByIdIn(kept.stream().map(DocumentKeyset.Row::id).toList()).forEach(d -> byId.put(d.getId(), d));
        List<GoodsReceiptResponse> items = toResponses(kept.stream().map(r -> byId.get(r.id())).toList());
        return new CursorPage<>(items, rows.size() > size ? DocumentKeyset.next(LIST_TAG, kept.getLast()) : null);
    }

    private static final String LIST_TAG = "goods-receipts";

    /**
     * {@code invoiceStatus} of a goods receipt as SQL, over {@code purchasing} tables only — so unlike
     * payment status it filters the page directly and pages stay full. Must agree with
     * {@link Billing#statusOf} (a test lists every state both ways).
     */
    private static final String INVOICE_BY_STATUS_SQL = """
            (CASE
               WHEN reversal_of_id IS NOT NULL
                 OR EXISTS (SELECT 1 FROM purchasing.goods_receipt r WHERE r.reversal_of_id = goods_receipt.id) THEN 'NOT_BILLABLE'
               WHEN NOT EXISTS (SELECT 1 FROM purchasing.goods_receipt_line gl
                                JOIN purchasing.supplier_invoice_line il ON il.goods_receipt_line_id = gl.id
                                WHERE gl.goods_receipt_id = goods_receipt.id) THEN 'NOT_INVOICED'
               WHEN EXISTS (SELECT 1 FROM purchasing.goods_receipt_line gl
                            WHERE gl.goods_receipt_id = goods_receipt.id
                              AND gl.quantity > (SELECT COALESCE(SUM(il.quantity), 0) FROM purchasing.supplier_invoice_line il
                                                 WHERE il.goods_receipt_line_id = gl.id)) THEN 'PARTIALLY_INVOICED'
               ELSE 'INVOICED' END) = ANY (string_to_array(?, ','))""";

    private static List<DocumentKeyset.Condition> filters(UUID branchId, UUID warehouseId, UUID supplierId,
                                                          UUID purchaseOrderId, Set<InvoiceStatus> invoiceStatus) {
        List<DocumentKeyset.Condition> conditions = DocumentKeyset.filters("branch_id", branchId,
                "warehouse_id", warehouseId, "supplier_id", supplierId, "purchase_order_id", purchaseOrderId);
        conditions.add(new DocumentKeyset.Condition(INVOICE_BY_STATUS_SQL,
                invoiceStatus == null || invoiceStatus.isEmpty() ? null
                        : invoiceStatus.stream().map(Enum::name).collect(java.util.stream.Collectors.joining(","))));
        return conditions;
    }


    // ---------------------------------------------------------------- helpers

    /** Dr Inventory / Cr GRNI, one entry per receipt — the standard posting (spec §9.6). GRNI is
     *  tagged with the supplier so "received, not yet billed" is answerable per supplier without a
     *  separate table (the same reasoning that makes AR/AP a query over tagged journal lines). */
    private void postGrnJournalEntry(GoodsReceipt receipt) {
        UUID inventoryAccount = requiredAccounts.require(receipt.getOrganizationId(), AccountRole.INVENTORY);
        UUID grniAccount = requiredAccounts.require(receipt.getOrganizationId(), AccountRole.GRNI);

        BigDecimal total = receipt.getLines().stream()
                .map(line -> line.getQuantity().multiply(line.getUnitCost())
                        .setScale(MONEY_SCALE, RoundingMode.HALF_UP))
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        List<JournalLineCommand> lines = List.of(
                new JournalLineCommand(inventoryAccount, total, BigDecimal.ZERO, null, null, null,
                        null, null, "Goods receipt " + receipt.getGrnNo()),
                new JournalLineCommand(grniAccount, BigDecimal.ZERO, total, null, receipt.getSupplierId(),
                        null, null, null, "Goods receipt " + receipt.getGrnNo()));

        posting.post(new JournalCommand(receipt.getOrganizationId(), receipt.getBranchId(),
                receipt.getOccurredAt(), SourceDocType.GRN, receipt.getId(),
                "Goods receipt " + receipt.getGrnNo(), lines));
    }

    /** Same has()-then-404-then-require() shape as {@code InventoryService.requireWarehouseAdjustable}
     *  — a caller with no visibility at all on this warehouse must not be able to tell it apart from
     *  one that doesn't exist (rule 16), even on a create-shaped operation with no prior resource to
     *  load. A caller who *can* see the warehouse but lacks {@code RECEIVE} there gets an ordinary
     *  403 instead. */
    private void requireWarehouseReceivable(UUID warehouseId) {
        if (!authorization.has(PurchasingPermission.READ, ScopeRef.warehouse(warehouseId))) {
            audit.record("SECURITY.PERMISSION_DENIED", "SCOPE", warehouseId,
                    Map.of("permission", PurchasingPermission.READ.code(),
                            "scopeType", "WAREHOUSE",
                            "principal", authorization.current().id().toString()));
            throw DomainException.notFound(WAREHOUSE_NOT_FOUND, "warehouse", warehouseId);
        }
        authorization.require(PurchasingPermission.RECEIVE, ScopeRef.warehouse(warehouseId));
    }

    private static UUID resolvedBatchId(GoodsReceiptLine line) {
        return GoodsReceiptLine.NIL_BATCH.equals(line.getBatchId()) ? null : line.getBatchId();
    }

    private static PurchaseOrderLine requireLine(PurchaseOrder order, UUID lineId) {
        return order.getLines().stream().filter(l -> l.getId().equals(lineId)).findFirst()
                .orElseThrow(() -> DomainException.notFound(PO_LINE_NOT_FOUND, "purchase order line", lineId));
    }

    private static DomainException alreadyReversed(GoodsReceipt original) {
        return new DomainException(GOODS_RECEIPT_ALREADY_REVERSED,
                "goods receipt " + original.getGrnNo() + " has already been reversed");
    }

    /** Same READ-then-404 shape as {@code PurchaseOrderService.requireReadable}: confirmed to exist
     *  only once the caller is known to hold {@code PURCHASING.READ} at its warehouse (an
     *  organization grant covers it — core plan 19f.3), so an out-of-scope id and a nonexistent one
     *  are indistinguishable (rule 16). */
    private GoodsReceipt requireReadableGrn(UUID id) {
        GoodsReceipt receipt = goodsReceipts.findById(id)
                .orElseThrow(() -> DomainException.notFound(GRN_NOT_FOUND, "goods receipt", id));
        if (!authorization.has(PurchasingPermission.READ, ScopeRef.warehouse(receipt.getWarehouseId()))) {
            audit.record("SECURITY.PERMISSION_DENIED", "SCOPE", id,
                    Map.of("permission", PurchasingPermission.READ.code(),
                            "scopeType", "WAREHOUSE",
                            "principal", authorization.current().id().toString()));
            throw DomainException.notFound(GRN_NOT_FOUND, "goods receipt", id);
        }
        return receipt;
    }

    private String scopedKey(String idempotencyKey) {
        return authorization.current().id() + ":" + idempotencyKey;
    }

    private GoodsReceiptResponse toResponse(GoodsReceipt receipt) {
        return toResponses(List.of(receipt)).getFirst();
    }

    /** Every code and name the page shows, resolved once for the whole page (one lookup per type). */
    private List<GoodsReceiptResponse> toResponses(List<GoodsReceipt> page) {
        PurchasingLabels.Request request = labels.request();
        for (GoodsReceipt receipt : page) {
            request.branch(receipt.getBranchId()).warehouse(receipt.getWarehouseId()).supplier(receipt.getSupplierId());
            receipt.getLines().forEach(line -> request.product(line.getProductId()).uom(line.getUomId()));
        }
        PurchasingLabels.Labels names = request.resolve();
        Billing billing = billingOf(page);
        return page.stream().map(receipt -> {
            SupplierSummary supplier = names.supplier(receipt.getSupplierId());
            List<GoodsReceiptLineResponse> lines = receipt.getLines().stream().map(line -> {
                ProductSummary product = names.product(line.getProductId());
                return new GoodsReceiptLineResponse(line.getId(), line.getPurchaseOrderLineId(), line.getLineNo(),
                        line.getProductId(), product.code(), product.name(), line.getUomId(),
                        names.uom(line.getUomId()).code(), resolvedBatchId(line), line.getQuantity(),
                        billing.billed(line), line.getUnitCost());
            }).toList();
            return new GoodsReceiptResponse(receipt.getId(), receipt.getOrganizationId(),
                    receipt.getBranchId(), names.branch(receipt.getBranchId()).code(),
                    receipt.getWarehouseId(), names.warehouse(receipt.getWarehouseId()).code(),
                    receipt.getSupplierId(), supplier.code(), supplier.name(),
                    receipt.getPurchaseOrderId(), receipt.getGrnNo(), receipt.getReversalOfId(),
                    receipt.getOccurredAt(), receipt.getMemo(), receipt.getCreatedAt(), billing.statusOf(receipt), lines);
        }).toList();
    }

    /** What the supplier invoices have billed against a page's receipt lines, and which receipts can
     *  never be billed — two queries for the whole page (core plan 21f). */
    private Billing billingOf(List<GoodsReceipt> page) {
        List<UUID> lineIds = page.stream().flatMap(r -> r.getLines().stream()).map(GoodsReceiptLine::getId).toList();
        Map<UUID, BigDecimal> billed = new HashMap<>();
        Set<UUID> reversed = Set.of();
        if (!lineIds.isEmpty()) {
            for (Object[] row : invoiceLines.sumQuantityByGoodsReceiptLineIds(lineIds)) {
                billed.put((UUID) row[0], (BigDecimal) row[1]);
            }
            reversed = goodsReceipts.findReversedAmong(page.stream().map(GoodsReceipt::getId).toList());
        }
        return new Billing(billed, reversed);
    }

    private record Billing(Map<UUID, BigDecimal> billedByLine, Set<UUID> reversedReceipts) {

        BigDecimal billed(GoodsReceiptLine line) {
            return billedByLine.getOrDefault(line.getId(), BigDecimal.ZERO);
        }

        /** Mirrors {@code INVOICE_BY_STATUS_SQL}: a reversed receipt and its reversal are never billable. */
        InvoiceStatus statusOf(GoodsReceipt receipt) {
            if (reversedReceipts.contains(receipt.getId()) || receipt.getReversalOfId() != null) {
                return InvoiceStatus.NOT_BILLABLE;
            }
            boolean any = false;
            boolean complete = true;
            for (GoodsReceiptLine line : receipt.getLines()) {
                BigDecimal billed = billed(line);
                any |= billed.signum() > 0;
                complete &= billed.compareTo(line.getQuantity()) >= 0;
            }
            return !any ? InvoiceStatus.NOT_INVOICED
                    : complete ? InvoiceStatus.INVOICED : InvoiceStatus.PARTIALLY_INVOICED;
        }
    }
}
