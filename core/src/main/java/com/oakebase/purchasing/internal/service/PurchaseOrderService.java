package com.oakebase.purchasing.internal.service;

import com.oakebase.catalog.api.query.ProductQuery;
import com.oakebase.catalog.api.query.UomConverter;
import com.oakebase.catalog.api.view.ConvertedLine;
import com.oakebase.platform.api.audit.AuditLog;
import com.oakebase.platform.api.error.DomainException;
import com.oakebase.platform.api.idempotency.IdempotencyGuard;
import com.oakebase.platform.api.idempotency.IdempotentResult;
import com.oakebase.platform.api.security.AuthorizationService;
import com.oakebase.platform.api.security.ScopeRef;
import com.oakebase.platform.api.sequence.SequenceRef;
import com.oakebase.platform.api.sequence.SequenceService;
import com.oakebase.purchasing.internal.domain.PurchaseOrder;
import com.oakebase.purchasing.internal.domain.PurchaseOrderLine;
import com.oakebase.purchasing.internal.domain.PurchaseOrderLineSpec;
import com.oakebase.purchasing.api.type.PurchaseOrderStatus;
import com.oakebase.purchasing.internal.permission.PurchasingPermission;
import com.oakebase.purchasing.internal.persistence.PurchaseOrderRepository;
import com.oakebase.purchasing.internal.service.command.CreatePurchaseOrderCommand;
import com.oakebase.purchasing.internal.service.command.PurchaseOrderLineCommand;
import com.oakebase.purchasing.internal.web.response.PurchaseOrderLineResponse;
import com.oakebase.purchasing.internal.web.response.PurchaseOrderResponse;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.oakebase.purchasing.internal.error.PurchasingError.PURCHASE_ORDER_NOT_FOUND;

/**
 * The transaction boundary for {@link PurchaseOrder} — the only aggregate in this module with a
 * draft/approval lifecycle (plan 12's "Why"). Every mutating command loads the PO via
 * {@link PurchaseOrderRepository#findForUpdate} uniformly, not just the ones the design review
 * specifically proved need it — one simple rule ("this row is locked for the whole operation") is
 * easier to keep correct than remembering which specific transitions race which other ones.
 */
@Service
@Transactional(readOnly = true)
public class PurchaseOrderService {

    private final PurchaseOrderRepository orders;
    private final PurchasingValidation validation;
    private final ProductQuery products;
    private final UomConverter uomConverter;
    private final SequenceService sequences;
    private final AuthorizationService authorization;
    private final AuditLog audit;
    private final IdempotencyGuard idempotency;

    PurchaseOrderService(PurchaseOrderRepository orders, PurchasingValidation validation,
                        ProductQuery products, UomConverter uomConverter,
                        SequenceService sequences, AuthorizationService authorization,
                        AuditLog audit, IdempotencyGuard idempotency) {
        this.orders = orders;
        this.validation = validation;
        this.products = products;
        this.uomConverter = uomConverter;
        this.sequences = sequences;
        this.authorization = authorization;
        this.audit = audit;
        this.idempotency = idempotency;
    }

    // ---------------------------------------------------------------- commands

    @Transactional
    public IdempotentResult<PurchaseOrderResponse> create(String idempotencyKey,
                                                          CreatePurchaseOrderCommand command) {
        return idempotency.execute("purchasing.purchaseOrder.create", scopedKey(idempotencyKey),
                command, 201, PurchaseOrderResponse.class, () -> doCreate(command));
    }

    private PurchaseOrderResponse doCreate(CreatePurchaseOrderCommand command) {
        authorization.require(PurchasingPermission.MANAGE, ScopeRef.organization(command.organizationId()));
        validation.requireActiveBranchInOrg(command.branchId(), command.organizationId());
        validation.requireActiveSupplierInOrg(command.supplierId(), command.organizationId());

        List<PurchaseOrderLineSpec> specs = new ArrayList<>();
        for (PurchaseOrderLineCommand line : command.lines()) {
            validation.requireActiveProductInOrg(line.productId(), command.organizationId());
            UUID baseUom = products.baseUomOf(line.productId())
                    .orElseThrow(() -> new IllegalStateException(
                            "product " + line.productId() + " has no base unit"));
            ConvertedLine converted = uomConverter.convert(line.productId(), line.quantity(),
                    line.unitCost(), line.uomId(), baseUom);
            specs.add(new PurchaseOrderLineSpec(line.productId(), line.uomId(),
                    converted.quantity(), converted.unitCost(), line.taxCodeId()));
        }

        String poNo = sequences.next(SequenceRef.of(command.organizationId(), "PURCHASE_ORDER", "PO-"));
        PurchaseOrder order = PurchaseOrder.create(command.organizationId(), command.branchId(),
                command.supplierId(), poNo, command.occurredAt(), command.memo(), specs);
        return toResponse(orders.saveAndFlush(order));
    }

    @Transactional
    public IdempotentResult<PurchaseOrderResponse> approve(String idempotencyKey, UUID id) {
        return idempotency.execute("purchasing.purchaseOrder.approve", scopedKey(idempotencyKey),
                id, 200, PurchaseOrderResponse.class, () -> {
                    PurchaseOrder order = requireLockedFor(id, PurchasingPermission.APPROVE);
                    order.approve();
                    orders.flush();
                    return toResponse(order);
                });
    }

    @Transactional
    public IdempotentResult<PurchaseOrderResponse> cancel(String idempotencyKey, UUID id) {
        return idempotency.execute("purchasing.purchaseOrder.cancel", scopedKey(idempotencyKey),
                id, 200, PurchaseOrderResponse.class, () -> {
                    PurchaseOrder order = requireLockedFor(id, PurchasingPermission.MANAGE);
                    order.cancel();
                    orders.flush();
                    return toResponse(order);
                });
    }

    @Transactional
    public IdempotentResult<PurchaseOrderResponse> close(String idempotencyKey, UUID id) {
        return idempotency.execute("purchasing.purchaseOrder.close", scopedKey(idempotencyKey),
                id, 200, PurchaseOrderResponse.class, () -> {
                    PurchaseOrder order = requireLockedFor(id, PurchasingPermission.MANAGE);
                    order.close();
                    orders.flush();
                    return toResponse(order);
                });
    }

    // ---------------------------------------------------------------- queries

    public PurchaseOrderResponse getById(UUID id) {
        return toResponse(requireReadable(id));
    }

    /** All-or-nothing by organization scope, same shape as {@code AccountService.listFor}. */
    @Transactional(readOnly = true)
    public List<PurchaseOrderResponse> listFor(UUID organizationId, PurchaseOrderStatus status) {
        if (!authorization.has(PurchasingPermission.READ, ScopeRef.organization(organizationId))) {
            return List.of();
        }
        List<PurchaseOrder> found = status == null
                ? orders.findByOrganizationIdOrderByOccurredAtDesc(organizationId)
                : orders.findByOrganizationIdAndStatusOrderByOccurredAtDesc(organizationId, status);
        return found.stream().map(PurchaseOrderService::toResponse).toList();
    }

    // ---------------------------------------------------------------- helpers

    /** For {@code GoodsReceiptService} — locks and returns the PO, having already confirmed it
     *  belongs to {@code organizationId} (the caller's own responsibility to have checked scope). */
    PurchaseOrder lockForReceipt(UUID id) {
        return orders.findForUpdate(id)
                .orElseThrow(() -> DomainException.notFound(PURCHASE_ORDER_NOT_FOUND, "purchase order", id));
    }

    /** {@code saveAndFlush}, not {@code save} — {@code GoodsReceiptService} calls this mid-transaction,
     *  before posting stock movements and a journal entry that don't touch this row and so would
     *  never trigger an auto-flush on their own. Flushing here means a DB-level violation on the PO
     *  row surfaces before either of those other modules does any work, not silently at commit. */
    void save(PurchaseOrder order) {
        orders.saveAndFlush(order);
    }

    private PurchaseOrder requireReadable(UUID id) {
        PurchaseOrder order = orders.findById(id)
                .orElseThrow(() -> DomainException.notFound(PURCHASE_ORDER_NOT_FOUND, "purchase order", id));
        if (!authorization.has(PurchasingPermission.READ, ScopeRef.organization(order.getOrganizationId()))) {
            audit.record("SECURITY.PERMISSION_DENIED", "SCOPE", id,
                    Map.of("permission", PurchasingPermission.READ.code(),
                            "scopeType", "ORGANIZATION",
                            "principal", authorization.current().id().toString()));
            throw DomainException.notFound(PURCHASE_ORDER_NOT_FOUND, "purchase order", id);
        }
        return order;
    }

    /** Loads and locks (rows this operation is about to mutate — every write here goes through
     *  this one method, so "the PO row is locked for the whole operation" stays a single rule
     *  rather than something to remember per transition). Checks READ first (404, not 403, and
     *  audits the identical check that actually failed — not the {@code action} permission that's
     *  only reached once READ has already passed), then {@code action}. */
    private PurchaseOrder requireLockedFor(UUID id, PurchasingPermission action) {
        PurchaseOrder order = orders.findForUpdate(id)
                .orElseThrow(() -> DomainException.notFound(PURCHASE_ORDER_NOT_FOUND, "purchase order", id));
        if (!authorization.has(PurchasingPermission.READ, ScopeRef.organization(order.getOrganizationId()))) {
            audit.record("SECURITY.PERMISSION_DENIED", "SCOPE", id,
                    Map.of("permission", PurchasingPermission.READ.code(),
                            "scopeType", "ORGANIZATION",
                            "principal", authorization.current().id().toString()));
            throw DomainException.notFound(PURCHASE_ORDER_NOT_FOUND, "purchase order", id);
        }
        authorization.require(action, ScopeRef.organization(order.getOrganizationId()));
        return order;
    }

    private String scopedKey(String idempotencyKey) {
        return authorization.current().id() + ":" + idempotencyKey;
    }

    private static PurchaseOrderResponse toResponse(PurchaseOrder order) {
        List<PurchaseOrderLineResponse> lines = order.getLines().stream()
                .map(PurchaseOrderService::toResponse).toList();
        return new PurchaseOrderResponse(order.getId(), order.getOrganizationId(),
                order.getBranchId(), order.getSupplierId(), order.getPoNo(), order.getStatus(),
                order.getOccurredAt(), order.getMemo(), order.getVersion(), lines);
    }

    private static PurchaseOrderLineResponse toResponse(PurchaseOrderLine line) {
        return new PurchaseOrderLineResponse(line.getId(), line.getLineNo(), line.getProductId(),
                line.getUomId(), line.getOrderedQuantity(), line.getReceivedQuantity(),
                line.getUnitCost(), line.getTaxCodeId());
    }
}
