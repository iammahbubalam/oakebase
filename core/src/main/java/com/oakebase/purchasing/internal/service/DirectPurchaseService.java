package com.oakebase.purchasing.internal.service;

import com.oakebase.accounting.api.command.JournalCommand;
import com.oakebase.accounting.api.command.JournalLineCommand;
import com.oakebase.accounting.api.command.PostingService;
import com.oakebase.accounting.api.type.AccountRole;
import com.oakebase.accounting.api.type.SourceDocType;
import com.oakebase.catalog.api.query.ProductQuery;
import com.oakebase.catalog.api.query.UomConverter;
import com.oakebase.catalog.api.view.ConvertedLine;
import com.oakebase.inventory.api.command.BatchCommand;
import com.oakebase.inventory.api.command.PostMovementCommand;
import com.oakebase.inventory.api.command.StockLedger;
import com.oakebase.inventory.api.type.MovementType;
import com.oakebase.inventory.api.view.BatchView;
import com.oakebase.organization.api.query.OrganizationQuery;
import com.oakebase.platform.api.audit.AuditLog;
import com.oakebase.platform.api.error.DomainException;
import com.oakebase.platform.api.idempotency.IdempotencyGuard;
import com.oakebase.platform.api.idempotency.IdempotentResult;
import com.oakebase.platform.api.security.AuthorizationService;
import com.oakebase.platform.api.security.ScopeRef;
import com.oakebase.platform.api.sequence.SequenceRef;
import com.oakebase.platform.api.sequence.SequenceService;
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
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.oakebase.purchasing.internal.error.PurchasingError.DIRECT_PURCHASE_NOT_FOUND;
import static com.oakebase.purchasing.internal.error.PurchasingError.WAREHOUSE_NOT_FOUND;

/**
 * The transaction boundary for {@link DirectPurchase} — the informal flow (plan 12's "Why"). One
 * command, one transaction: convert every line to the product's base unit, resolve batches exactly
 * as {@code GoodsReceiptService} does, post the stock movements, then one journal entry —
 * {@code Dr Inventory / Cr AP_CONTROL[supplier]}, no {@code GRNI}, no VAT, ever (plan 13: it never
 * settles at creation any more — see {@link DirectPurchase}'s own javadoc).
 *
 * <p>{@code DIRECT_PURCHASE} is checked at the receiving warehouse, same reasoning as
 * {@code PURCHASING.RECEIVE} — a storekeeper buying milk off a farmer's cart is not an accountant.
 */
@Service
@Transactional(readOnly = true)
public class DirectPurchaseService {

    private final DirectPurchaseRepository purchases;
    private final PurchasingValidation validation;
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

    DirectPurchaseService(DirectPurchaseRepository purchases, PurchasingValidation validation,
                         ProductQuery products, UomConverter uomConverter, BatchCommand batches,
                         OrganizationQuery organizations, StockLedger stockLedger,
                         PostingService posting, RequiredAccounts requiredAccounts,
                         PaymentStatusReader paymentStatusReader, SequenceService sequences,
                         AuthorizationService authorization, AuditLog audit,
                         IdempotencyGuard idempotency, PurchasingMetrics metrics) {
        this.purchases = purchases;
        this.validation = validation;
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
        // Authorize on the caller-supplied warehouseId FIRST, before any cross-referencing check
        // reveals whether other caller-supplied ids (branchId, organizationId itself) are real —
        // otherwise an authenticated caller holding DIRECT_PURCHASE nowhere near this organization
        // could learn, from which of WAREHOUSE_INACTIVE/BRANCH_INACTIVE/BRANCH_INACTIVE comes back,
        // that a given branch genuinely belongs to a foreign organization. Once this passes, the
        // caller has proven real authority over warehouseId, and requireActiveWarehouseInOrg below
        // only ever tells them something about their own warehouse's real organization, not a
        // foreign one — closing the same oracle GoodsReceiptService.doReceive was fixed for.
        requireWarehouseForDirectPurchase(command.warehouseId());
        validation.requireActiveWarehouseInOrg(command.warehouseId(), organizationId);
        validation.requireActiveBranchInOrg(command.branchId(), organizationId);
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
        DirectPurchase purchase = DirectPurchase.record(organizationId, command.branchId(),
                command.warehouseId(), command.supplierId(), referenceNo,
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
            stockLedger.post(new PostMovementCommand(purchase.getWarehouseId(), line.getProductId(),
                    resolvedBatchId(line), line.getQuantity(), line.getUnitCost(),
                    MovementType.RECEIPT, "DIRECT_PURCHASE", purchase.getId(), purchase.getOccurredAt()));
        }

        postDirectPurchaseJournalEntry(purchase);
        metrics.documentPosted("direct_purchase");
        return toResponse(purchase);
    }

    // ---------------------------------------------------------------- queries

    public DirectPurchaseResponse getById(UUID id) {
        return toResponse(requireReadable(id));
    }

    // ---------------------------------------------------------------- helpers

    /** Plan 13: always {@code Dr Inventory / Cr AP_CONTROL[supplier]} for the full amount — a
     *  {@code DirectPurchase} never settles at creation any more; see the aggregate's own javadoc. */
    private void postDirectPurchaseJournalEntry(DirectPurchase purchase) {
        UUID inventoryAccount = requiredAccounts.require(purchase.getOrganizationId(), AccountRole.INVENTORY);
        UUID apAccount = requiredAccounts.require(purchase.getOrganizationId(), AccountRole.AP_CONTROL);

        BigDecimal total = purchase.total();

        List<JournalLineCommand> lines = List.of(
                new JournalLineCommand(inventoryAccount, total, BigDecimal.ZERO, null, null, null,
                        null, null, "Direct purchase " + purchase.getReferenceNo()),
                new JournalLineCommand(apAccount, BigDecimal.ZERO, total, null,
                        purchase.getSupplierId(), null, null, null,
                        "Direct purchase " + purchase.getReferenceNo()));

        posting.post(new JournalCommand(purchase.getOrganizationId(), purchase.getBranchId(),
                purchase.getOccurredAt(), SourceDocType.DIRECT_PURCHASE, purchase.getId(),
                "Direct purchase " + purchase.getReferenceNo(), lines));
    }

    /** Same has()-then-404-then-require() shape as {@code InventoryService.requireWarehouseAdjustable}
     *  / {@code GoodsReceiptService.requireWarehouseReceivable} — a caller with no visibility at all
     *  on this warehouse must not be able to tell it apart from one that doesn't exist (rule 16). */
    private void requireWarehouseForDirectPurchase(UUID warehouseId) {
        if (!authorization.has(PurchasingPermission.READ, ScopeRef.warehouse(warehouseId))) {
            audit.record("SECURITY.PERMISSION_DENIED", "SCOPE", warehouseId,
                    Map.of("permission", PurchasingPermission.READ.code(),
                            "scopeType", "WAREHOUSE",
                            "principal", authorization.current().id().toString()));
            throw DomainException.notFound(WAREHOUSE_NOT_FOUND, "warehouse", warehouseId);
        }
        authorization.require(PurchasingPermission.DIRECT_PURCHASE, ScopeRef.warehouse(warehouseId));
    }

    private static UUID resolvedBatchId(DirectPurchaseLine line) {
        return DirectPurchaseLine.NIL_BATCH.equals(line.getBatchId()) ? null : line.getBatchId();
    }

    private DirectPurchase requireReadable(UUID id) {
        DirectPurchase purchase = purchases.findById(id)
                .orElseThrow(() -> DomainException.notFound(DIRECT_PURCHASE_NOT_FOUND, "direct purchase", id));
        if (!authorization.has(PurchasingPermission.READ, ScopeRef.organization(purchase.getOrganizationId()))) {
            audit.record("SECURITY.PERMISSION_DENIED", "SCOPE", id,
                    Map.of("permission", PurchasingPermission.READ.code(),
                            "scopeType", "ORGANIZATION",
                            "principal", authorization.current().id().toString()));
            throw DomainException.notFound(DIRECT_PURCHASE_NOT_FOUND, "direct purchase", id);
        }
        return purchase;
    }

    private String scopedKey(String idempotencyKey) {
        return authorization.current().id() + ":" + idempotencyKey;
    }

    private DirectPurchaseResponse toResponse(DirectPurchase purchase) {
        List<DirectPurchaseLineResponse> lines = purchase.getLines().stream()
                .map(DirectPurchaseService::toResponse).toList();
        PaymentSummary summary = paymentStatusReader.summarize(
                PaidDocumentType.DIRECT_PURCHASE, purchase.getId(), purchase.getSupplierId(),
                purchase.total());
        return new DirectPurchaseResponse(purchase.getId(), purchase.getOrganizationId(),
                purchase.getBranchId(), purchase.getWarehouseId(), purchase.getSupplierId(),
                purchase.getReferenceNo(), purchase.getOccurredAt(), purchase.getMemo(),
                purchase.getCreatedAt(), summary.status(), summary.amountOutstanding(), lines);
    }

    private static DirectPurchaseLineResponse toResponse(DirectPurchaseLine line) {
        return new DirectPurchaseLineResponse(line.getId(), line.getLineNo(), line.getProductId(),
                line.getUomId(), resolvedBatchId(line), line.getQuantity(), line.getUnitCost());
    }
}
