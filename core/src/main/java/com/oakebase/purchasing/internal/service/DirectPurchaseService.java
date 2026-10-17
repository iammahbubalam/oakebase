package com.oakebase.purchasing.internal.service;

import com.oakebase.accounting.api.command.JournalCommand;
import com.oakebase.accounting.api.command.JournalLineCommand;
import com.oakebase.accounting.api.command.PostingService;
import com.oakebase.accounting.api.type.AccountRole;
import com.oakebase.accounting.api.type.SourceDocType;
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
import com.oakebase.purchasing.api.type.PaymentStatus;
import com.oakebase.organization.api.view.LocationView;
import com.oakebase.platform.api.audit.AuditLog;
import com.oakebase.platform.api.error.DomainException;
import com.oakebase.platform.api.idempotency.IdempotencyGuard;
import com.oakebase.platform.api.idempotency.IdempotentResult;
import com.oakebase.platform.api.jdbc.DocumentKeyset;
import com.oakebase.platform.api.security.AuthorizationService;
import com.oakebase.platform.api.sequence.SequenceRef;
import com.oakebase.platform.api.sequence.SequenceService;
import com.oakebase.platform.api.web.Cursor;
import com.oakebase.platform.api.web.CursorPage;
import com.oakebase.purchasing.api.type.PaidDocumentType;
import com.oakebase.purchasing.internal.domain.DirectPurchase.DirectPurchaseLineSpec;
import com.oakebase.purchasing.internal.domain.DirectPurchase;
import com.oakebase.purchasing.internal.domain.DirectPurchaseLine;
import com.oakebase.purchasing.internal.permission.PurchasingPermission;
import com.oakebase.purchasing.internal.persistence.DirectPurchaseRepository;
import com.oakebase.purchasing.internal.service.PaymentStatusReader.PaymentSummary;
import com.oakebase.purchasing.internal.service.command.DirectPurchaseLineCommand;
import com.oakebase.purchasing.internal.service.command.RecordDirectPurchaseCommand;
import com.oakebase.purchasing.internal.web.response.DirectPurchaseLineResponse;
import com.oakebase.purchasing.internal.web.response.DirectPurchaseResponse;
import com.oakebase.supplier.api.view.SupplierSummary;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Optional;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static com.oakebase.purchasing.internal.error.PurchasingError.DIRECT_PURCHASE_NOT_FOUND;

/**
 * The transaction boundary for {@link DirectPurchase} — the informal flow (plan 12's "Why"). One
 * command, one transaction: convert every line to the product's base unit, resolve batches exactly
 * as {@code GoodsReceiptService} does, post the stock movements, then one journal entry —
 * {@code Dr Inventory / Cr AP_CONTROL[supplier]}, no {@code GRNI}, no VAT, ever (plan 13: it never
 * settles at creation any more — see {@link DirectPurchase}'s own javadoc).
 *
 * <p>{@code DIRECT_PURCHASE} is checked at the receiving location, same reasoning as
 * {@code PURCHASING.RECEIVE} — a storekeeper buying milk off a farmer's cart is not an accountant.
 */
@Service
@Transactional(readOnly = true)
public class DirectPurchaseService {

    private final DirectPurchaseRepository purchases;
    private final PurchasingValidation validation;
    private final PurchasingLocations locations;
    private final ProductQuery products;
    private final UomConverter uomConverter;
    private final BatchCommand batches;
    private final OrganizationQuery organizations;
    private final StockLedger stockLedger;
    private final PostingService posting;
    private final RequiredAccounts requiredAccounts;
    private final PaymentStatusReader paymentStatusReader;
    private final SequenceService sequences;
    private final AuthorizationService authorization;
    private final AuditLog audit;
    private final IdempotencyGuard idempotency;
    private final PurchasingMetrics metrics;
    private final PurchasingLabels labels;
    private final JdbcTemplate jdbc;

    DirectPurchaseService(DirectPurchaseRepository purchases, PurchasingValidation validation,
                         PurchasingLocations locations,
                         ProductQuery products, UomConverter uomConverter, BatchCommand batches,
                         OrganizationQuery organizations, StockLedger stockLedger,
                         PostingService posting, RequiredAccounts requiredAccounts,
                         PaymentStatusReader paymentStatusReader, SequenceService sequences,
                         AuthorizationService authorization, AuditLog audit,
                         IdempotencyGuard idempotency, PurchasingMetrics metrics,
                       PurchasingLabels labels, JdbcTemplate jdbc) {
        this.labels = labels;
        this.jdbc = jdbc;
        this.purchases = purchases;
        this.validation = validation;
        this.locations = locations;
        this.products = products;
        this.uomConverter = uomConverter;
        this.batches = batches;
        this.organizations = organizations;
        this.stockLedger = stockLedger;
        this.posting = posting;
        this.requiredAccounts = requiredAccounts;
        this.paymentStatusReader = paymentStatusReader;
        this.sequences = sequences;
        this.authorization = authorization;
        this.audit = audit;
        this.idempotency = idempotency;
        this.metrics = metrics;
    }

    // ---------------------------------------------------------------- commands

    @Transactional
    public IdempotentResult<DirectPurchaseResponse> record(String idempotencyKey,
                                                           RecordDirectPurchaseCommand command) {
        return idempotency.execute("purchasing.directPurchase.record", scopedKey(idempotencyKey),
                command, 201, DirectPurchaseResponse.class, () -> doRecord(command));
    }

    private DirectPurchaseResponse doRecord(RecordDirectPurchaseCommand command) {
        UUID organizationId = command.organizationId();
        // Authorize on the caller-supplied locationId FIRST, before any cross-referencing check
        // reveals whether the other caller-supplied ids (organizationId itself, the supplier) are
        // real — otherwise an authenticated caller holding DIRECT_PURCHASE nowhere near this
        // organization could probe a foreign organization's ids by which error comes back. Once this
        // passes, the caller has proven real authority over the location, and what the checks
        // below say is only ever about their own organization — closing the oracle
        // GoodsReceiptService.doReceive had too.
        LocationView point = locations.requireReceivable(command.locationId(), organizationId,
                PurchasingPermission.DIRECT_PURCHASE);
        validation.requireActiveSupplierInOrg(command.supplierId(), organizationId);

        ZoneId zone = organizations.timezoneOf(organizationId);
        LocalDate occurredOn = command.occurredAt().atZone(zone).toLocalDate();

        List<DirectPurchaseLineSpec> specs = new ArrayList<>();
        for (DirectPurchaseLineCommand line : command.lines()) {
            validation.requireActiveProductInOrg(line.productId(), organizationId);
            UUID baseUom = products.baseUomOf(line.productId())
                    .orElseThrow(() -> new IllegalStateException(
                            "product " + line.productId() + " has no base unit"));
            ConvertedLine converted = uomConverter.convert(line.productId(), line.quantity(),
                    line.unitCost(), line.uomId(), baseUom);

            UUID batchId = null;
            if (products.isBatchTracked(line.productId())) {
                String batchNo = line.batchNo() != null ? line.batchNo()
                        : "LOT-" + occurredOn.format(DateTimeFormatter.BASIC_ISO_DATE);
                LocalDate manufacturedOn = line.manufacturedOn() != null ? line.manufacturedOn() : occurredOn;
                BatchView batch = batches.createIfAbsent(line.productId(), batchNo, manufacturedOn,
                        line.expiresOn());
                batchId = batch.id();
            }

            specs.add(new DirectPurchaseLineSpec(line.productId(), line.uomId(), batchId,
                    converted.quantity(), converted.unitCost()));
        }

        String referenceNo = sequences.next(SequenceRef.of(organizationId, "DIRECT_PURCHASE", "DP-"));
        DirectPurchase purchase = DirectPurchase.record(organizationId,
                command.locationId(), point.effectiveOrgUnitId(), command.supplierId(), referenceNo,
                command.occurredAt(), command.memo(), authorization.current().id(), specs);
        purchase = purchases.saveAndFlush(purchase);

        // Sorted by (productId, batchId), not request/line order — module-auditor/
        // definition-of-done-auditor, sixth pass, live: posting in request order deadlocked
        // against a concurrent sales confirm/delivery locking stock_balance rows in (productId,
        // batchId) order, the convention sales settled on over rounds 3-5. Same fix, same reasoning
        // as DeliveryService.doReverse's own receipt-posting loop.
        List<DirectPurchaseLine> lockOrdered = purchase.getLines().stream()
                .sorted(Comparator.comparing(DirectPurchaseLine::getProductId)
                        .thenComparing(DirectPurchaseService::resolvedBatchId,
                                Comparator.nullsFirst(Comparator.naturalOrder())))
                .toList();
        for (DirectPurchaseLine line : lockOrdered) {
            stockLedger.post(new PostMovementCommand(purchase.getLocationId(), line.getProductId(),
                    resolvedBatchId(line), line.getQuantity(), line.getUnitCost(),
                    MovementType.RECEIPT, "DIRECT_PURCHASE", purchase.getId(), purchase.getOccurredAt()));
        }

        postDirectPurchaseJournalEntry(purchase, point.id());
        metrics.documentPosted("direct_purchase");
        return toResponse(purchase);
    }

    // ---------------------------------------------------------------- queries

    public DirectPurchaseResponse getById(UUID id) {
        return toResponse(requireReadable(id));
    }

    /**
     * The organization's direct purchases, each with its live payment status, newest first by {@code (occurred_at, id)} (core plan 18e), at every location the caller's READ reaches, narrowed to
     * {@code locationId} and/or to purchases stamped with {@code orgUnitId} or a unit beneath it (core plan 25). Out of
     * scope reads as an empty page, indistinguishable from "none yet" (rule 16); {@code from}/{@code to}
     * inclusive.
     */
    @Transactional(readOnly = true)
    public CursorPage<DirectPurchaseResponse> list(UUID organizationId, UUID locationId, UUID orgUnitId,
                                                   UUID supplierId, Instant from, Instant to, Set<PaymentStatus> paymentStatus, String q, String cursor, int limit) {
        // Every location the caller's READ reaches, narrowed by the location / org unit asked for (core plan 25).
        Optional<List<DocumentKeyset.Condition>> where = locations.listConditions(organizationId, locationId, orgUnitId)
                .map(c -> DocumentKeyset.and(c, DocumentKeyset.containing(q, "reference_no")));
        if (where.isEmpty()) {
            return CursorPage.empty();
        }
        int size = Cursor.limit(limit);
        if (paymentStatus != null && !paymentStatus.isEmpty()) {
            // Payment status lives in the ledger, so rows are read in chunks and filtered (core plan 21e).
            DocumentKeyset.Filtered filtered = DocumentKeyset.pageKeeping(jdbc, "purchasing.direct_purchase", organizationId,
                    places(where.get(), DocumentKeyset.filters("supplier_id", supplierId)), from, to, cursor, LIST_TAG, size,
                    chunk -> withStatus(chunk, paymentStatus));
            return respond(filtered.rows(), filtered.nextCursor());
        }
        List<DocumentKeyset.Row> rows = DocumentKeyset.page(jdbc, "purchasing.direct_purchase", organizationId,
                places(where.get(), DocumentKeyset.filters("supplier_id", supplierId)), from, to, DocumentKeyset.after(cursor, LIST_TAG), size);
        List<DocumentKeyset.Row> kept = rows.size() > size ? rows.subList(0, size) : rows;
        return respond(kept, rows.size() > size ? DocumentKeyset.next(LIST_TAG, kept.getLast()) : null);
    }

    private static List<DocumentKeyset.Condition> places(List<DocumentKeyset.Condition> place,
                                                         List<DocumentKeyset.Condition> more) {
        List<DocumentKeyset.Condition> all = new java.util.ArrayList<>(place);
        all.addAll(more);
        return all;
    }

    private CursorPage<DirectPurchaseResponse> respond(List<DocumentKeyset.Row> kept, String nextCursor) {
        List<DirectPurchase> documents = purchases.findAllWithLinesByIdIn(kept.stream().map(DocumentKeyset.Row::id).toList());
        Map<UUID, DirectPurchase> byId = new HashMap<>();
        documents.forEach(d -> byId.put(d.getId(), d));
        return new CursorPage<>(toResponses(kept.stream().map(r -> byId.get(r.id())).toList()), nextCursor);
    }

    /** The rows of one chunk whose live payment status is among {@code wanted} — one ledger read. */
    private List<DocumentKeyset.Row> withStatus(List<DocumentKeyset.Row> chunk, Set<PaymentStatus> wanted) {
        Map<UUID, DirectPurchase> byId = new HashMap<>();
        purchases.findAllWithLinesByIdIn(chunk.stream().map(DocumentKeyset.Row::id).toList())
                .forEach(d -> byId.put(d.getId(), d));
        Map<UUID, BigDecimal> totals = new HashMap<>();
        byId.values().forEach(d -> totals.put(d.getId(), d.total()));
        Map<UUID, PaymentSummary> payments = paymentStatusReader.summarizeAll(PaidDocumentType.DIRECT_PURCHASE, totals);
        return chunk.stream().filter(r -> wanted.contains(payments.get(r.id()).status())).toList();
    }

    private static final String LIST_TAG = "direct-purchases";


    // ---------------------------------------------------------------- helpers

    /** Plan 13: always {@code Dr Inventory / Cr AP_CONTROL[supplier]} for the full amount — a
     *  {@code DirectPurchase} never settles at creation any more; see the aggregate's own javadoc. */
    private void postDirectPurchaseJournalEntry(DirectPurchase purchase, @Nullable UUID locationId) {
        UUID inventoryAccount = requiredAccounts.require(purchase.getOrganizationId(), AccountRole.INVENTORY);
        UUID apAccount = requiredAccounts.require(purchase.getOrganizationId(), AccountRole.AP_CONTROL);

        BigDecimal total = purchase.total();

        List<JournalLineCommand> lines = List.of(
                new JournalLineCommand(inventoryAccount, total, BigDecimal.ZERO, null, null, null, null, "Direct purchase " + purchase.getReferenceNo()),
                new JournalLineCommand(apAccount, BigDecimal.ZERO, total, null,
                        purchase.getSupplierId(), null, null,
                        "Direct purchase " + purchase.getReferenceNo()));

        posting.post(new JournalCommand(purchase.getOrganizationId(), locationId, purchase.getOrgUnitId(),
                purchase.getOccurredAt(), SourceDocType.DIRECT_PURCHASE, purchase.getId(),
                "Direct purchase " + purchase.getReferenceNo(), lines));
    }

    private static UUID resolvedBatchId(DirectPurchaseLine line) {
        return DirectPurchaseLine.NIL_BATCH.equals(line.getBatchId()) ? null : line.getBatchId();
    }

    private DirectPurchase requireReadable(UUID id) {
        DirectPurchase purchase = purchases.findById(id)
                .orElseThrow(() -> DomainException.notFound(DIRECT_PURCHASE_NOT_FOUND, "direct purchase", id));
        // READ at the place that received the goods; an organization grant covers it (core plan 19f.3 / 23).
        if (!locations.canRead(purchase.getLocationId())) {
            audit.record("SECURITY.PERMISSION_DENIED", "SCOPE", id,
                    Map.of("permission", PurchasingPermission.READ.code(),
                            "scopeType", "LOCATION",
                            "principal", authorization.current().id().toString()));
            throw DomainException.notFound(DIRECT_PURCHASE_NOT_FOUND, "direct purchase", id);
        }
        return purchase;
    }

    private String scopedKey(String idempotencyKey) {
        return authorization.current().id() + ":" + idempotencyKey;
    }

    private DirectPurchaseResponse toResponse(DirectPurchase purchase) {
        return toResponses(List.of(purchase)).getFirst();
    }

    /** A page with one lookup per referenced type: payment status (one ledger read), then names. */
    private List<DirectPurchaseResponse> toResponses(List<DirectPurchase> page) {
        Map<UUID, BigDecimal> totals = new HashMap<>();
        page.forEach(purchase -> totals.put(purchase.getId(), purchase.total()));
        Map<UUID, PaymentSummary> payments = paymentStatusReader.summarizeAll(PaidDocumentType.DIRECT_PURCHASE, totals);
        PurchasingLabels.Request request = labels.request().baseUnits();
        for (DirectPurchase purchase : page) {
            request.location(purchase.getLocationId()).supplier(purchase.getSupplierId());
            purchase.getLines().forEach(line -> request.product(line.getProductId()).uom(line.getUomId()));
        }
        PurchasingLabels.Labels names = request.resolve();
        return page.stream().map(purchase -> {
            SupplierSummary supplier = names.supplier(purchase.getSupplierId());
            PaymentSummary summary = payments.get(purchase.getId());
            List<DirectPurchaseLineResponse> lines = purchase.getLines().stream().map(line -> {
                ProductSummary product = names.product(line.getProductId());
                return new DirectPurchaseLineResponse(line.getId(), line.getLineNo(), line.getProductId(),
                        product.code(), product.name(), line.getUomId(), names.uom(line.getUomId()).code(),
                        names.baseUom(line.getProductId()).id(), names.baseUom(line.getProductId()).code(),
                        resolvedBatchId(line), line.getQuantity(), line.getUnitCost());
            }).toList();
            return new DirectPurchaseResponse(purchase.getId(), purchase.getOrganizationId(),
                    names.location(purchase.getLocationId()), purchase.getOrgUnitId(),
                    purchase.getSupplierId(), supplier.code(), supplier.name(), purchase.getReferenceNo(),
                    purchase.getOccurredAt(), purchase.getMemo(), purchase.getCreatedAt(), purchase.getCreatedBy(), summary.status(),
                    summary.amountOutstanding(), lines);
        }).toList();
    }
}
