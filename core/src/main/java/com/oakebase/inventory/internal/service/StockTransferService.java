package com.oakebase.inventory.internal.service;

import com.oakebase.catalog.api.query.ProductQuery;
import com.oakebase.catalog.api.view.ProductSummary;
import com.oakebase.inventory.api.type.StockTransferStatus;
import com.oakebase.organization.api.view.LocationRef;
import com.oakebase.inventory.api.view.StockTransferLineView;
import com.oakebase.inventory.api.view.StockTransferView;
import com.oakebase.inventory.api.view.TransferResultView;
import com.oakebase.inventory.internal.domain.StockBalance;
import com.oakebase.inventory.internal.domain.StockMovement;
import com.oakebase.inventory.internal.domain.StockTransfer;
import com.oakebase.inventory.internal.domain.StockTransfer.DispatchEntry;
import com.oakebase.inventory.internal.domain.StockTransfer.LineSpec;
import com.oakebase.inventory.internal.domain.StockTransfer.ReceiveEntry;
import com.oakebase.inventory.internal.domain.StockTransfer.Side;
import com.oakebase.inventory.internal.domain.StockTransferLine;
import com.oakebase.inventory.internal.permission.InventoryPermission;
import com.oakebase.inventory.internal.persistence.StockTransferRepository;
import com.oakebase.inventory.internal.service.InventoryService.MovementPair;
import com.oakebase.inventory.internal.service.command.DispatchTransferCommand;
import com.oakebase.inventory.internal.service.command.OpenTransferCommand;
import com.oakebase.inventory.internal.service.command.ReceiveTransferCommand;
import com.oakebase.inventory.internal.service.command.TransferStockCommand;
import com.oakebase.organization.api.query.LocationQuery;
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
import com.oakebase.platform.api.web.SearchText;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import static com.oakebase.inventory.internal.error.InventoryError.LOCATION_INACTIVE;
import static com.oakebase.inventory.internal.error.InventoryError.LOCATION_NOT_FOUND;
import static com.oakebase.inventory.internal.error.InventoryError.TRANSFER_NOT_FOUND;
import static com.oakebase.inventory.internal.error.InventoryError.TRANSIT_UNAVAILABLE;

/**
 * The transaction boundary for stock transfers (core plan 23c): ask for stock, send it, receive it,
 * refuse or withdraw a request, or do the lot at once. Every command is one method, one transaction
 * and one idempotency key (rules 6 and 13).
 *
 * <p><strong>Who may do what, and where.</strong> The permission is checked at the location the
 * action is about, by that point's own scope — {@link InventoryLocations#scopeOf} — so a location role
 * reaches its location, a location role its location and an organization role both:
 * <ul>
 *   <li>request, cancel — {@code TRANSFER_REQUEST} at the <em>receiving</em> point;</li>
 *   <li>send, dispatch, reject — {@code TRANSFER_DISPATCH} at the <em>sending</em> point;</li>
 *   <li>receive — {@code TRANSFER_RECEIVE} at the receiving point.</li>
 * </ul>
 * A person with none of {@code READ} and the three transfer permissions at an end gets the same 404 an
 * unknown id gets (rule 16); one who can see it but lacks the action gets 403. The <em>other</em> end of
 * a request need not be visible to the requester — a location asks a location it holds no grant at;
 * choosing where to ask is the whole point.
 *
 * <p><strong>Where the stock is meanwhile.</strong> Dispatch moves it out of the sender into the
 * organization's system in-transit location; receiving moves it from there into the receiver and writes
 * any shortfall off as a {@code TRANSIT_LOSS}. Stock is always at exactly one place, so the ledger
 * reconciles at every moment. No journal entry: inventory is one general-ledger account for the whole
 * organization, so moving it between places changes no balance there.
 */
@Service
@Transactional(readOnly = true)
public class StockTransferService {

    private static final String LIST_TAG = "stock-transfers";

    private final StockTransferRepository transfers;
    private final InventoryService inventory;
    private final LocationQuery locations;
    private final ProductQuery products;
    private final AuthorizationService authorization;
    private final AuditLog audit;
    private final IdempotencyGuard idempotency;
    private final SequenceService sequences;
    private final JdbcTemplate jdbc;
    private final InventoryLocations access;

    StockTransferService(StockTransferRepository transfers, InventoryService inventory,
                         LocationQuery locations, ProductQuery products,
                         AuthorizationService authorization, AuditLog audit,
                         IdempotencyGuard idempotency, SequenceService sequences, JdbcTemplate jdbc,
                         InventoryLocations access) {
        this.transfers = transfers;
        this.inventory = inventory;
        this.locations = locations;
        this.products = products;
        this.authorization = authorization;
        this.audit = audit;
        this.idempotency = idempotency;
        this.sequences = sequences;
        this.jdbc = jdbc;
        this.access = access;
    }

    // ---------------------------------------------------------------- commands

    /** A receiver asks a sender for stock. Nothing moves yet. */
    @Transactional
    public IdempotentResult<StockTransferView> request(String idempotencyKey, OpenTransferCommand command) {
        return idempotency.execute("inventory.stockTransfer.request", scopedKey(idempotencyKey), command,
                201, StockTransferView.class, () -> toView(doRequest(command)));
    }

    private StockTransfer doRequest(OpenTransferCommand command) {
        LocationView to = visible(command.toLocationId());
        requireAt(InventoryPermission.TRANSFER_REQUEST, to);
        LocationView from = counterpart(command.fromLocationId(), to.organizationId());
        requireUsable(from);
        requireUsableDestination(to);
        return open(from, to, Side.TO, command);
    }

    /** A sender creates a transfer and puts the stock on the road in the same breath. */
    @Transactional
    public IdempotentResult<StockTransferView> send(String idempotencyKey, OpenTransferCommand command) {
        return idempotency.execute("inventory.stockTransfer.send", scopedKey(idempotencyKey), command,
                201, StockTransferView.class, () -> toView(doSend(command)));
    }

    private StockTransfer doSend(OpenTransferCommand command) {
        LocationView from = visible(command.fromLocationId());
        requireAt(InventoryPermission.TRANSFER_DISPATCH, from);
        LocationView to = counterpart(command.toLocationId(), from.organizationId());
        requireUsable(from);
        requireUsableDestination(to);
        StockTransfer transfer = open(from, to, Side.FROM, command);
        dispatchNow(transfer, from, wholeRequest(transfer), instantOf(command.occurredAt()));
        return transfer;
    }

    /** The sender puts what it really has on the road. */
    @Transactional
    public IdempotentResult<StockTransferView> dispatch(String idempotencyKey, UUID id, DispatchTransferCommand command) {
        return idempotency.execute("inventory.stockTransfer.dispatch", scopedKey(idempotencyKey),
                Map.of("id", id, "command", command), 200, StockTransferView.class,
                () -> toView(doDispatch(id, command)));
    }

    private StockTransfer doDispatch(UUID id, DispatchTransferCommand command) {
        StockTransfer transfer = lockedVisible(id);
        LocationView from = point(transfer.getFromLocationId());
        requireAt(InventoryPermission.TRANSFER_DISPATCH, from);
        requireUsable(from);
        requireUsableDestination(point(transfer.getToLocationId()));
        List<DispatchEntry> entries = command.lines() == null ? List.of() : command.lines().stream()
                .map(line -> new DispatchEntry(line.lineNo(), line.batchId(), line.quantity())).toList();
        dispatchNow(transfer, from, entries, instantOf(command.occurredAt()));
        return transfer;
    }

    /** The receiver confirms what arrived; anything missing is written off from transit. */
    @Transactional
    public IdempotentResult<StockTransferView> receive(String idempotencyKey, UUID id, ReceiveTransferCommand command) {
        return idempotency.execute("inventory.stockTransfer.receive", scopedKey(idempotencyKey),
                Map.of("id", id, "command", command), 200, StockTransferView.class,
                () -> toView(doReceive(id, command)));
    }

    private StockTransfer doReceive(UUID id, ReceiveTransferCommand command) {
        StockTransfer transfer = lockedVisible(id);
        LocationView to = point(transfer.getToLocationId());
        requireAt(InventoryPermission.TRANSFER_RECEIVE, to);
        List<ReceiveEntry> entries = command.lines() == null ? null : command.lines().stream()
                .map(line -> new ReceiveEntry(line.lineNo(), line.quantity())).toList();
        receiveNow(transfer, to, entries, instantOf(command.occurredAt()));
        return transfer;
    }

    /** The sender refuses a request. */
    @Transactional
    public IdempotentResult<StockTransferView> reject(String idempotencyKey, UUID id) {
        return idempotency.execute("inventory.stockTransfer.reject", scopedKey(idempotencyKey), Map.of("id", id),
                200, StockTransferView.class, () -> {
                    StockTransfer transfer = lockedVisible(id);
                    requireAt(InventoryPermission.TRANSFER_DISPATCH, point(transfer.getFromLocationId()));
                    transfer.reject();
                    return toView(flushed(transfer));
                });
    }

    /** The requester withdraws a request that nobody has acted on. */
    @Transactional
    public IdempotentResult<StockTransferView> cancel(String idempotencyKey, UUID id) {
        return idempotency.execute("inventory.stockTransfer.cancel", scopedKey(idempotencyKey), Map.of("id", id),
                200, StockTransferView.class, () -> {
                    StockTransfer transfer = lockedVisible(id);
                    requireAt(InventoryPermission.TRANSFER_REQUEST, point(transfer.getToLocationId()));
                    transfer.cancel();
                    return toView(flushed(transfer));
                });
    }

    /**
     * The instant transfer ({@code POST /inventory/transfers}): one product, sent and received in one
     * transaction by someone allowed to do both ends. The same aggregate and the same postings as the
     * staged flow — the stock still passes through the in-transit location — so there is one path.
     */
    @Transactional
    public IdempotentResult<TransferResultView> transfer(String idempotencyKey, TransferStockCommand command) {
        return idempotency.execute("inventory.transfer", scopedKey(idempotencyKey), command, 201,
                TransferResultView.class, () -> doInstant(command));
    }

    private TransferResultView doInstant(TransferStockCommand command) {
        LocationView from = visible(command.fromLocationId());
        requireAt(InventoryPermission.TRANSFER_DISPATCH, from);
        LocationView to = visible(command.toLocationId());
        requireAt(InventoryPermission.TRANSFER_RECEIVE, to);
        if (!from.organizationId().equals(to.organizationId())) {
            throw locationNotVisible(to.id());
        }
        requireUsable(from);
        requireUsableDestination(to);
        Instant at = instantOf(command.occurredAt());
        StockTransfer transfer = open(from, to, Side.FROM, new OpenTransferCommand(from.id(), to.id(), at, null,
                List.of(new OpenTransferCommand.Line(command.productId(), command.batchId(), command.quantity()))));
        MovementPair sent = dispatchNow(transfer, from, wholeRequest(transfer), at).getFirst();
        MovementPair arrived = receiveNow(transfer, to, null, at).getFirst();
        return new TransferResultView(sent.out(), arrived.in(), transfer.getId(), transfer.getTransferNo());
    }

    // ---------------------------------------------------------------- queries

    public StockTransferView getById(UUID id) {
        StockTransfer transfer = transfers.findById(id).orElseThrow(() -> notFound(id));
        requireVisible(transfer);
        return toView(transfer);
    }

    /**
     * The organization's transfers newest first. A person sees the transfers that touch a location
     * they hold one of the inventory permissions at ({@link InventoryLocations}) — an organization-wide holder sees all of them —
     * and an organization they hold none in reads as an empty page (rule 16).
     *
     * @param q a fragment of the transfer number, case-insensitive
     */
    @Transactional(readOnly = true)
    public CursorPage<StockTransferView> list(UUID organizationId, @Nullable UUID fromLocationId,
                                              @Nullable UUID toLocationId, @Nullable StockTransferStatus status,
                                              @Nullable String q, @Nullable String cursor, int limit) {
        Set<UUID> places = access.visibleLocations(organizationId);
        if (places != null && places.isEmpty()) {
            return CursorPage.empty();
        }
        int size = Cursor.limit(limit);
        String search = SearchText.normalize(q);
        List<DocumentKeyset.Condition> conditions = DocumentKeyset.filters(
                "from_location_id", fromLocationId, "to_location_id", toLocationId,
                "status", status == null ? null : status.name());
        conditions.add(new DocumentKeyset.Condition("lower(transfer_no) LIKE ? ESCAPE '\\'",
                search == null ? null : SearchText.contains(search)));
        conditions.add(new DocumentKeyset.Condition("ARRAY[from_location_id::text, to_location_id::text] && string_to_array(?, ',')",
                places == null ? null : places.stream().map(UUID::toString).collect(Collectors.joining(","))));

        List<DocumentKeyset.Row> rows = DocumentKeyset.page(jdbc, "inventory.stock_transfer", organizationId,
                conditions, null, null, DocumentKeyset.after(cursor, LIST_TAG), size);
        List<DocumentKeyset.Row> kept = rows.size() > size ? rows.subList(0, size) : rows;
        Map<UUID, StockTransfer> byId = new HashMap<>();
        transfers.findAllWithLinesByIdIn(kept.stream().map(DocumentKeyset.Row::id).toList())
                .forEach(t -> byId.put(t.getId(), t));
        List<StockTransferView> items = toViews(kept.stream().map(r -> byId.get(r.id())).toList());
        return new CursorPage<>(items, rows.size() > size ? DocumentKeyset.next(LIST_TAG, kept.getLast()) : null);
    }

    // ---------------------------------------------------------------- posting

    private StockTransfer open(LocationView from, LocationView to, Side side, OpenTransferCommand command) {
        // An open transfer makes both ends "in use": hold them against a concurrent archive, in id order.
        boolean fromFirst = from.id().compareTo(to.id()) <= 0;
        inventory.holdInUse(fromFirst ? from : to);
        inventory.holdInUse(fromFirst ? to : from);
        UUID organizationId = from.organizationId();
        List<LineSpec> specs = new ArrayList<>();
        for (OpenTransferCommand.Line line : command.lines()) {
            inventory.requireProductInOrganization(line.productId(), organizationId);
            // A batch named on a request is checked now; a tracked product with none is the sender's to choose.
            UUID batch = line.batchId() == null ? null : inventory.resolveBatch(line.productId(), line.batchId(), false);
            specs.add(new LineSpec(line.productId(), batch == null || StockBalance.NIL_BATCH.equals(batch) ? null : batch,
                    line.quantity()));
        }
        String number = sequences.next(SequenceRef.of(organizationId, "STOCK_TRANSFER", "TRF-"));
        return transfers.saveAndFlush(StockTransfer.open(organizationId, number, from.id(), to.id(), side,
                instantOf(command.occurredAt()), command.memo(), specs));
    }

    /** Every requested line, in full, from the batch the request named (if any). */
    private static List<DispatchEntry> wholeRequest(StockTransfer transfer) {
        return transfer.getLines().stream()
                .map(line -> new DispatchEntry(line.getLineNo(),
                        StockBalance.NIL_BATCH.equals(line.getBatchId()) ? null : line.getBatchId(),
                        line.getRequestedQuantity()))
                .toList();
    }

    /** Sender to transit, one pair per line that carries stock. */
    private List<MovementPair> dispatchNow(StockTransfer transfer, LocationView from, List<DispatchEntry> entries,
                                           Instant at) {
        LocationView transit = transitOf(transfer.getOrganizationId());
        List<StockTransferLine> carrying = transfer.dispatch(entries, at,
                (productId, named) -> inventory.resolveBatch(productId, named, true), authorization.current().id());
        List<MovementPair> posted = new ArrayList<>();
        for (StockTransferLine line : inLockOrder(carrying)) {
            MovementPair pair = inventory.postTransferPair(from, transit, line.getProductId(), line.getBatchId(),
                    line.getDispatchedQuantity(), transfer.getId(), at);
            line.freezeCost(pair.out().unitCost());
            posted.add(pair);
        }
        flushed(transfer);
        return posted;
    }

    /** Transit to receiver for what arrived; what did not is written off from transit. */
    private List<MovementPair> receiveNow(StockTransfer transfer, LocationView to, @Nullable List<ReceiveEntry> entries,
                                          Instant at) {
        LocationView transit = transitOf(transfer.getOrganizationId());
        List<StockTransferLine> carrying = transfer.receive(entries, at, authorization.current().id());
        List<MovementPair> posted = new ArrayList<>();
        List<StockMovement> losses = new ArrayList<>();
        for (StockTransferLine line : inLockOrder(carrying)) {
            BigDecimal received = line.getReceivedQuantity();
            if (received.signum() > 0) {
                posted.add(inventory.postTransferPair(transit, to, line.getProductId(), line.getBatchId(), received,
                        transfer.getId(), at));
            }
            BigDecimal shortage = line.getShortageQuantity();
            if (shortage.signum() > 0) {
                losses.add(inventory.writeTransitLoss(transit, line.getProductId(), line.getBatchId(), shortage,
                        transfer.getId(), at));
            }
        }
        // One entry for the whole receipt, charged to the location that counted the shortage.
        inventory.postTransitLossEntry(losses, to);
        flushed(transfer);
        return posted;
    }

    /**
     * Balance rows are locked as they are first touched, so two transfers must touch products in the
     * same order or two lines could each hold what the other needs. Sorted by (product, batch), the
     * order every transfer takes them in.
     */
    private static List<StockTransferLine> inLockOrder(List<StockTransferLine> lines) {
        return lines.stream().sorted(Comparator.comparing(StockTransferLine::getProductId)
                .thenComparing(StockTransferLine::getBatchId)).toList();
    }

    private StockTransfer flushed(StockTransfer transfer) {
        return transfers.saveAndFlush(transfer);
    }

    // ---------------------------------------------------------------- authorization and lookup

    private String scopedKey(String idempotencyKey) {
        return authorization.current().id() + ":" + idempotencyKey;
    }

    private static Instant instantOf(@Nullable Instant occurredAt) {
        return occurredAt != null ? occurredAt : Instant.now();
    }

    /** A location that exists; the caller's right to know about it is checked by {@link #requireAt}. */
    private LocationView visible(UUID id) {
        return locations.findById(id).orElseThrow(() -> locationNotVisible(id));
    }

    /** The other end of a transfer: it must exist in the <em>same</em> organization, else it does not exist for the caller. */
    private LocationView counterpart(UUID id, UUID organizationId) {
        return locations.findById(id).filter(point -> point.organizationId().equals(organizationId))
                .orElseThrow(() -> locationNotVisible(id));
    }

    private LocationView point(UUID id) {
        return locations.findById(id).orElseThrow(() -> locationNotVisible(id));
    }

    /** A transfer's destination must be usable and able to hold the stock that will arrive. */
    private static void requireUsableDestination(LocationView to) {
        requireUsable(to);
        InventoryService.requireCanHold(to);
    }

    private static void requireUsable(LocationView point) {
        if (!InventoryService.usable(point)) {
            throw DomainException.conflict(LOCATION_INACTIVE,
                    "location " + point.id() + " does not exist, is archived, or is the system transit location",
                    Map.of("locationId", point.id().toString()));
        }
    }

    private LocationView transitOf(UUID organizationId) {
        return locations.transitOf(organizationId).orElseThrow(() -> new DomainException(TRANSIT_UNAVAILABLE,
                "organization " + organizationId + " has no system in-transit location"));
    }

    /**
     * 404 for a person who has nothing to do with this place, 403 for one who can see it but may not
     * do {@code action} (rule 16, and the shape every other module's write path takes).
     */
    private void requireAt(InventoryPermission action, LocationView point) {
        if (!access.canSee(point)) {
            audit.record("SECURITY.PERMISSION_DENIED", "SCOPE", point.id(),
                    Map.of("permission", action.code(), "scopeType", "LOCATION",
                            "principal", authorization.current().id().toString()));
            throw locationNotVisible(point.id());
        }
        authorization.require(action, InventoryLocations.scopeOf(point));
    }

    /** Loads the transfer for a state change, 404 unless the caller can see one of its two ends. */
    private StockTransfer lockedVisible(UUID id) {
        StockTransfer transfer = transfers.findForUpdate(id).orElseThrow(() -> notFound(id));
        requireVisible(transfer);
        return transfer;
    }

    private void requireVisible(StockTransfer transfer) {
        Map<UUID, LocationView> ends = locations.findAllById(
                List.of(transfer.getFromLocationId(), transfer.getToLocationId()));
        if (ends.values().stream().noneMatch(access::canSee)) {
            audit.record("SECURITY.PERMISSION_DENIED", "SCOPE", transfer.getId(),
                    Map.of("permission", InventoryPermission.READ.code(), "scopeType", "STOCK_TRANSFER",
                            "principal", authorization.current().id().toString()));
            throw notFound(transfer.getId());
        }
    }

    private static DomainException notFound(UUID id) {
        return DomainException.notFound(TRANSFER_NOT_FOUND, "stock transfer", id);
    }

    private static DomainException locationNotVisible(UUID id) {
        return new DomainException(LOCATION_NOT_FOUND, "No location with id " + id + " is visible to you.");
    }

    // ---------------------------------------------------------------- views

    private StockTransferView toView(StockTransfer transfer) {
        return toViews(List.of(transfer)).getFirst();
    }

    /** One lookup per kind of name for a whole page: the locations, then the products. */
    private List<StockTransferView> toViews(List<StockTransfer> page) {
        Set<UUID> pointIds = new HashSet<>();
        Set<UUID> productIds = new HashSet<>();
        for (StockTransfer transfer : page) {
            pointIds.add(transfer.getFromLocationId());
            pointIds.add(transfer.getToLocationId());
            transfer.getLines().forEach(line -> productIds.add(line.getProductId()));
        }
        Map<UUID, LocationView> points = locations.findAllById(pointIds);
        Map<UUID, ProductSummary> names = products.summariesOf(productIds);
        return page.stream().map(transfer -> new StockTransferView(
                transfer.getId(), transfer.getOrganizationId(), transfer.getTransferNo(), transfer.getStatus(),
                ref(points.get(transfer.getFromLocationId())), ref(points.get(transfer.getToLocationId())),
                transfer.getInitiatedBy().name(), transfer.getOccurredAt(), transfer.getDispatchedAt(),
                transfer.getDispatchedBy(), transfer.getReceivedAt(), transfer.getReceivedBy(), transfer.getMemo(),
                transfer.getCreatedAt(), transfer.getVersion(),
                transfer.getLines().stream().map(line -> toLineView(line, names.get(line.getProductId()))).toList()))
                .toList();
    }

    private static LocationRef ref(LocationView point) {
        return new LocationRef(point.id(), point.code(), point.name());
    }

    private static StockTransferLineView toLineView(StockTransferLine line, ProductSummary product) {
        return new StockTransferLineView(line.getLineNo(), line.getProductId(), product.code(), product.name(),
                StockBalance.NIL_BATCH.equals(line.getBatchId()) ? null : line.getBatchId(),
                line.getRequestedQuantity(), line.getDispatchedQuantity(), line.getReceivedQuantity(),
                line.getShortageQuantity(), line.getUnitCost());
    }
}
