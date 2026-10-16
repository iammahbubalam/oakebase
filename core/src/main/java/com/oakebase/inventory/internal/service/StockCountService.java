package com.oakebase.inventory.internal.service;

import com.oakebase.catalog.api.query.ProductQuery;
import com.oakebase.catalog.api.view.ProductSummary;
import com.oakebase.inventory.api.type.StockCountStatus;
import com.oakebase.inventory.api.view.StockCountLineView;
import com.oakebase.inventory.api.view.StockCountView;
import com.oakebase.inventory.internal.domain.StockBalance;
import com.oakebase.inventory.internal.domain.StockCount;
import com.oakebase.inventory.internal.domain.StockCount.Booked;
import com.oakebase.inventory.internal.domain.StockCount.LineSpec;
import com.oakebase.inventory.internal.domain.StockCountLine;
import com.oakebase.inventory.internal.domain.StockMovement;
import com.oakebase.inventory.internal.permission.InventoryPermission;
import com.oakebase.inventory.internal.persistence.StockCountRepository;
import com.oakebase.inventory.internal.service.InventoryService.CountItem;
import com.oakebase.inventory.internal.service.InventoryService.CountVariance;
import com.oakebase.inventory.internal.service.command.OpenStockCountCommand;
import com.oakebase.organization.api.query.LocationQuery;
import com.oakebase.organization.api.view.LocationRef;
import com.oakebase.organization.api.view.LocationView;
import com.oakebase.platform.api.audit.AuditLog;
import com.oakebase.platform.api.error.DomainException;
import com.oakebase.platform.api.idempotency.IdempotencyGuard;
import com.oakebase.platform.api.idempotency.IdempotentResult;
import com.oakebase.platform.api.jdbc.DocumentKeyset;
import com.oakebase.platform.api.security.AuthorizationService;
import com.oakebase.platform.api.sequence.SequenceRef;
import com.oakebase.platform.api.sequence.SequenceService;
import com.oakebase.platform.api.time.BusinessDates;
import com.oakebase.platform.api.web.Cursor;
import com.oakebase.platform.api.web.CursorPage;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.sql.Array;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static com.oakebase.inventory.internal.error.InventoryError.COUNT_LINE_INVALID;
import static com.oakebase.inventory.internal.error.InventoryError.COUNT_NOT_FOUND;
import static com.oakebase.inventory.internal.error.InventoryError.COUNT_UNIT_COST_REQUIRED;
import static com.oakebase.inventory.internal.error.InventoryError.LOCATION_INACTIVE;
import static com.oakebase.inventory.internal.error.InventoryError.LOCATION_NOT_FOUND;

/**
 * The transaction boundary of the stock count (core plan 28): one command, one method, one transaction. Counting is
 * {@code INVENTORY.COUNT} at the location; posting is also {@code INVENTORY.ADJUST}, because posting <em>is</em> a batch of
 * adjustments, and the same permission is what lets a person see the book quantity - without it the count is blind.
 *
 * <p>The variance is never typed. At post it is {@code counted - expected}, where <strong>expected is the book quantity as it
 * stood at the moment the shelf was looked at</strong>, replayed from the immutable stock ledger. A sale made after the count
 * started is already in the ledger and does not distort it; nothing has to be frozen while people count.
 */
@Service
@Transactional(readOnly = true)
public class StockCountService {

    private static final String LIST_TAG = "stock-counts";
    private static final String PREFILL_SQL = """
            SELECT product_id, batch_id FROM inventory.stock_balance
            WHERE location_id = ? AND quantity_on_hand <> 0 ORDER BY product_id, batch_id LIMIT 2001
            """;
    /** The book quantity of each item as of a moment: the ledger replayed, never the live balance. */
    private static final String EXPECTED_AS_OF_SQL = """
            SELECT product_id, batch_id, COALESCE(SUM(quantity), 0) AS expected FROM inventory.stock_movement
            WHERE location_id = ? AND occurred_at <= ? AND product_id = ANY (?)
            GROUP BY product_id, batch_id
            """;
    private static final String AVERAGE_COST_SQL = """
            SELECT product_id, batch_id, avg_unit_cost FROM inventory.stock_balance
            WHERE location_id = ? AND product_id = ANY (?)
            """;
    private static final int MAX_PREFILL = 2000;

    private final StockCountRepository counts;
    private final InventoryService inventory;
    private final InventoryLocations access;
    private final LocationQuery locations;
    private final ProductQuery products;
    private final AuthorizationService authorization;
    private final AuditLog audit;
    private final IdempotencyGuard idempotency;
    private final SequenceService sequences;
    private final BusinessDates businessDates;
    private final JdbcTemplate jdbc;

    StockCountService(StockCountRepository counts, InventoryService inventory, InventoryLocations access,
                      LocationQuery locations, ProductQuery products, AuthorizationService authorization,
                      AuditLog audit, IdempotencyGuard idempotency, SequenceService sequences,
                      BusinessDates businessDates, JdbcTemplate jdbc) {
        this.counts = counts;
        this.inventory = inventory;
        this.access = access;
        this.locations = locations;
        this.products = products;
        this.authorization = authorization;
        this.audit = audit;
        this.idempotency = idempotency;
        this.sequences = sequences;
        this.businessDates = businessDates;
        this.jdbc = jdbc;
    }

    // ---------------------------------------------------------------- commands

    @Transactional
    public IdempotentResult<StockCountView> open(String idempotencyKey, OpenStockCountCommand command) {
        return idempotency.execute("inventory.stockCount.open", scopedKey(idempotencyKey), command, 201,
                StockCountView.class, () -> view(doOpen(command)));
    }

    private StockCount doOpen(OpenStockCountCommand command) {
        LocationView point = locations.findById(command.locationId()).orElseThrow(() -> locationNotVisible(command.locationId()));
        requireAt(InventoryPermission.COUNT, point);
        if (!InventoryService.usable(point)) {
            throw DomainException.conflict(LOCATION_INACTIVE, "location " + point.id() + " is archived or is the in-transit location",
                    Map.of("locationId", point.id().toString()));
        }
        Instant countedAt = command.countedAt() != null ? command.countedAt() : Instant.now();
        businessDates.requireAcceptable(countedAt, false);

        Map<String, LineSpec> sheet = new LinkedHashMap<>();
        if (command.prefill() == OpenStockCountCommand.Prefill.ALL_STOCKED) {
            // The prefilled sheet says which products the books hold here - book information, so the same permission as the book quantity.
            authorization.require(InventoryPermission.ADJUST, InventoryLocations.scopeOf(point));
            List<CountItem> stocked = jdbc.query(PREFILL_SQL, (rs, _) -> new CountItem(rs.getObject(1, UUID.class),
                    rs.getObject(2, UUID.class)), point.id());
            if (stocked.size() > MAX_PREFILL) {
                throw new DomainException(COUNT_LINE_INVALID,
                        "more than " + MAX_PREFILL + " items are in stock here; count part of the shelf, or split it into zones");
            }
            stocked.forEach(item -> sheet.put(key(item.productId(), item.batchId()),
                    new LineSpec(item.productId(), item.batchId(), null, null, null)));
        }
        Set<String> requested = new java.util.HashSet<>();
        for (OpenStockCountCommand.Line line : command.lines() == null ? List.<OpenStockCountCommand.Line>of() : command.lines()) {
            UUID batch = inventory.resolveBatch(line.productId(), line.batchId(), false);
            inventory.requireProductInOrganization(line.productId(), point.organizationId());
            if (!requested.add(key(line.productId(), batch))) {
                // A line may fill in a prefilled one, but two lines for one item in a request are a mistake, not a merge.
                throw new DomainException(COUNT_LINE_INVALID, "product " + line.productId()
                        + " appears twice for the same batch; one line per product and batch");
            }
            sheet.put(key(line.productId(), batch),
                    new LineSpec(line.productId(), batch, line.countedQuantity(), line.unitCost(), line.reason()));
        }
        String number = sequences.next(SequenceRef.of(point.organizationId(), "STOCK_COUNT", "CNT-"));
        return counts.saveAndFlush(StockCount.open(point.organizationId(), number, point.id(), point.effectiveOrgUnitId(),
                countedAt, command.memo(), new ArrayList<>(sheet.values())));
    }

    /** Replaces the whole sheet (a PUT: the lines as they should now be). */
    @Transactional
    public StockCountView replaceLines(UUID id, long expectedVersion, List<OpenStockCountCommand.Line> lines,
                                       @Nullable Instant countedAt) {
        StockCount count = lockedVisible(id);
        LocationView point = point(count.getLocationId());
        requireAt(InventoryPermission.COUNT, point);
        count.requireVersion(expectedVersion);
        if (countedAt != null) {
            businessDates.requireAcceptable(countedAt, false);
        }
        List<LineSpec> specs = new ArrayList<>();
        for (OpenStockCountCommand.Line line : lines) {
            UUID batch = inventory.resolveBatch(line.productId(), line.batchId(), false);
            inventory.requireProductInOrganization(line.productId(), count.getOrganizationId());
            specs.add(new LineSpec(line.productId(), batch, line.countedQuantity(), line.unitCost(), line.reason()));
        }
        count.replaceLines(specs, countedAt);
        return view(counts.saveAndFlush(count));
    }

    @Transactional
    public IdempotentResult<StockCountView> cancel(String idempotencyKey, UUID id) {
        return idempotency.execute("inventory.stockCount.cancel", scopedKey(idempotencyKey), Map.of("id", id), 200,
                StockCountView.class, () -> {
                    StockCount count = lockedVisible(id);
                    requireAt(InventoryPermission.COUNT, point(count.getLocationId()));
                    count.cancel();
                    return view(counts.saveAndFlush(count));
                });
    }

    /**
     * Posts the count: locks the balances in the ledger's order, replays the book quantity as of the count, writes each
     * variance as an adjustment and one journal entry, and freezes what was booked.
     */
    @Transactional
    public IdempotentResult<StockCountView> post(String idempotencyKey, UUID id) {
        return idempotency.execute("inventory.stockCount.post", scopedKey(idempotencyKey), Map.of("id", id), 200,
                StockCountView.class, () -> view(doPost(id)));
    }

    private StockCount doPost(UUID id) {
        StockCount count = lockedVisible(id);
        LocationView point = point(count.getLocationId());
        requireAt(InventoryPermission.COUNT, point);
        authorization.require(InventoryPermission.ADJUST, InventoryLocations.scopeOf(point));
        count.requireDraft();
        if (!InventoryService.usable(point)) {
            throw DomainException.conflict(LOCATION_INACTIVE, "location " + point.id() + " is archived or is the in-transit location",
                    Map.of("locationId", point.id().toString()));
        }
        List<StockCountLine> counted = count.countedLines().stream()
                .sorted(Comparator.comparing(StockCountLine::getProductId).thenComparing(StockCountLine::getBatchId)).toList();
        count.requireCounted();

        // The location hold comes first, like every other stock command (hold the place, then lock the rows), then
        // lock the balances, then replay: a movement that commits between the last two cannot be missed.
        inventory.holdInUse(point);
        Map<CountItem, BigDecimal> averageCosts = inventory.lockForCount(point.id(),
                counted.stream().map(line -> new CountItem(line.getProductId(), line.getBatchId())).toList());
        Map<String, BigDecimal> expected = expectedAsOf(point.id(), count.getOccurredAt(), counted);

        List<CountVariance> variances = new ArrayList<>();
        Map<UUID, Booked> booked = new HashMap<>();
        for (StockCountLine line : counted) {
            BigDecimal book = expected.getOrDefault(key(line.getProductId(), line.getBatchId()), BigDecimal.ZERO);
            BigDecimal variance = line.getCountedQuantity().subtract(book);
            BigDecimal average = averageCosts.get(new CountItem(line.getProductId(), line.getBatchId()));
            BigDecimal gainCost = line.getUnitCost() != null && line.getUnitCost().signum() > 0 ? line.getUnitCost() : average;
            if (variance.signum() > 0 && (gainCost == null || gainCost.signum() == 0)) {
                throw new DomainException(COUNT_UNIT_COST_REQUIRED,
                        "product " + line.getProductId() + " has no average cost; give line " + line.getLineNo() + " a unit cost");
            }
            variances.add(new CountVariance(line.getProductId(), line.getBatchId(), variance, gainCost, line.getReason()));
            booked.put(line.getId(), new Booked(book, variance, variance.signum() > 0 ? gainCost : average));
        }
        List<StockMovement> written = inventory.postCountMovements(point, variances, count.getId(), count.getOccurredAt(),
                count.getOrgUnitId());
        // A loss is valued at the moving average the ledger actually used - freeze that, not the preview's estimate.
        for (StockCountLine line : counted) {
            Booked estimate = booked.get(line.getId());
            if (estimate.variance().signum() < 0) {
                written.stream().filter(m -> m.getProductId().equals(line.getProductId()) && m.getBatchId().equals(line.getBatchId()))
                        .findFirst().ifPresent(m -> booked.put(line.getId(),
                                new Booked(estimate.expectedQuantity(), estimate.variance(), m.getUnitCost())));
            }
        }
        count.post(Instant.now(), authorization.current().id(), booked);
        audit.record("INVENTORY.STOCK_COUNT_POSTED", "STOCK_COUNT", count.getId(), Map.of("countNo", count.getCountNo(),
                "location", point.code().value(), "adjustments", written.size()));
        return counts.saveAndFlush(count);
    }

    // ---------------------------------------------------------------- queries

    public StockCountView getById(UUID id) {
        StockCount count = counts.findById(id).orElseThrow(() -> notFound(id));
        requireReadable(count);
        return view(count);
    }

    public CursorPage<StockCountView> list(UUID organizationId, @Nullable UUID locationId,
                                           @Nullable StockCountStatus status, @Nullable String cursor, int limit) {
        Set<UUID> reach = access.visibleLocations(organizationId);
        var places = DocumentKeyset.places(reach, locationId, null);
        if (places.isEmpty()) {
            return CursorPage.empty();
        }
        int size = Cursor.limit(limit);
        List<DocumentKeyset.Condition> conditions = new ArrayList<>(places.get());
        conditions.addAll(DocumentKeyset.filters("status", status == null ? null : status.name()));
        List<DocumentKeyset.Row> rows = DocumentKeyset.page(jdbc, "inventory.stock_count", organizationId, conditions, null, null,
                DocumentKeyset.after(cursor, LIST_TAG), size);
        List<DocumentKeyset.Row> kept = rows.size() > size ? rows.subList(0, size) : rows;
        Map<UUID, StockCount> byId = new HashMap<>();
        counts.findAllWithLinesByIdIn(kept.stream().map(DocumentKeyset.Row::id).toList()).forEach(c -> byId.put(c.getId(), c));
        List<StockCount> page = kept.stream().map(r -> byId.get(r.id())).toList();
        Map<UUID, LocationView> pagePlaces = locations.findAllById(page.stream().map(StockCount::getLocationId).collect(java.util.stream.Collectors.toSet()));
        Map<UUID, LocationRef> refs = locations.refsOf(pagePlaces.keySet());
        List<StockCountView> items = page.stream().map(c -> summary(c, pagePlaces.get(c.getLocationId()), refs.get(c.getLocationId()))).toList();
        return new CursorPage<>(items, rows.size() > size ? DocumentKeyset.next(LIST_TAG, kept.getLast()) : null);
    }

    // ---------------------------------------------------------------- the view

    /** A row of the list: the header and the number of lines, never the lines - the list stays cheap however big the sheets are. */
    private StockCountView summary(StockCount count, LocationView point, LocationRef ref) {
        boolean book = authorization.has(InventoryPermission.ADJUST, InventoryLocations.scopeOf(point));
        return new StockCountView(count.getId(), count.getOrganizationId(), count.getCountNo(), ref, count.getOrgUnitId(),
                count.getStatus(), count.getOccurredAt(), count.getMemo(), count.getPostedAt(), count.getPostedBy(), book,
                count.getVersion(), count.getLines().size(), List.of());
    }

    private StockCountView view(StockCount count) {
        LocationView point = point(count.getLocationId());
        boolean book = authorization.has(InventoryPermission.ADJUST, InventoryLocations.scopeOf(point));
        boolean posted = count.getStatus() == StockCountStatus.POSTED;
        List<StockCountLine> lines = count.getLines();

        Map<String, BigDecimal> expected = Map.of();
        Map<String, BigDecimal> averages = Map.of();
        if (book && !posted && !lines.isEmpty()) {
            expected = expectedAsOf(point.id(), count.getOccurredAt(), lines);
            averages = averageCosts(point.id(), lines);
        }
        Map<UUID, ProductSummary> names = products.summariesOf(lines.stream().map(StockCountLine::getProductId).collect(java.util.stream.Collectors.toSet()));
        List<StockCountLineView> views = new ArrayList<>();
        for (StockCountLine line : lines) {
            BigDecimal book0 = null;
            BigDecimal variance = null;
            BigDecimal value = null;
            if (book && posted && line.getBookedVariance() != null) {
                book0 = line.getExpectedQuantity();
                variance = line.getBookedVariance();
                value = variance.multiply(line.getBookedUnitCost()).setScale(4, java.math.RoundingMode.HALF_UP);
            } else if (book && !posted) {
                book0 = expected.getOrDefault(key(line.getProductId(), line.getBatchId()), BigDecimal.ZERO);
                if (line.getCountedQuantity() != null) {
                    variance = line.getCountedQuantity().subtract(book0);
                    BigDecimal cost = variance.signum() > 0 && line.getUnitCost() != null ? line.getUnitCost()
                            : averages.getOrDefault(key(line.getProductId(), line.getBatchId()), BigDecimal.ZERO);
                    value = variance.multiply(cost).setScale(4, java.math.RoundingMode.HALF_UP);
                }
            }
            ProductSummary product = names.get(line.getProductId());
            views.add(new StockCountLineView(line.getId(), line.getLineNo(), line.getProductId(),
                    product == null ? "" : product.code().value(), product == null ? "" : product.name(), line.getBatchId(),
                    line.getCountedQuantity(), line.getUnitCost(), line.getReason(), book0, variance, value));
        }
        Map<UUID, LocationRef> refs = locations.refsOf(Set.of(point.id()));
        return new StockCountView(count.getId(), count.getOrganizationId(), count.getCountNo(), refs.get(point.id()),
                count.getOrgUnitId(), count.getStatus(), count.getOccurredAt(), count.getMemo(), count.getPostedAt(),
                count.getPostedBy(), book, count.getVersion(), views.size(), views);
    }

    /** One grouped query for the whole sheet - not one per line. */
    private Map<String, BigDecimal> expectedAsOf(UUID locationId, Instant at, List<StockCountLine> lines) {
        UUID[] productIds = lines.stream().map(StockCountLine::getProductId).distinct().toArray(UUID[]::new);
        Map<String, BigDecimal> result = new HashMap<>();
        jdbc.query(EXPECTED_AS_OF_SQL, rs -> {
            result.put(key(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class)), rs.getBigDecimal(3));
        }, locationId, java.sql.Timestamp.from(at), productIds);
        return result;
    }

    private Map<String, BigDecimal> averageCosts(UUID locationId, List<StockCountLine> lines) {
        UUID[] productIds = lines.stream().map(StockCountLine::getProductId).distinct().toArray(UUID[]::new);
        Map<String, BigDecimal> result = new HashMap<>();
        jdbc.query(AVERAGE_COST_SQL, rs -> {
            result.put(key(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class)), rs.getBigDecimal(3));
        }, locationId, productIds);
        return result;
    }

    // ---------------------------------------------------------------- authorization and lookup

    private static String key(UUID productId, UUID batchId) {
        return productId + "/" + (batchId == null ? StockBalance.NIL_BATCH : batchId);
    }

    private String scopedKey(String idempotencyKey) {
        return authorization.current().id() + ":" + idempotencyKey;
    }

    private LocationView point(UUID id) {
        return locations.findById(id).orElseThrow(() -> locationNotVisible(id));
    }

    /** 404 for a person who has nothing to do with this place, 403 for one who can see it but may not do {@code action} (rule 16). */
    private void requireAt(InventoryPermission action, LocationView point) {
        if (!access.canSee(point)) {
            audit.record("SECURITY.PERMISSION_DENIED", "SCOPE", point.id(),
                    Map.of("permission", action.code(), "scopeType", "LOCATION",
                            "principal", authorization.current().id().toString()));
            throw locationNotVisible(point.id());
        }
        authorization.require(action, InventoryLocations.scopeOf(point));
    }

    private StockCount lockedVisible(UUID id) {
        StockCount count = counts.findForUpdate(id).orElseThrow(() -> notFound(id));
        requireReadable(count);
        return count;
    }

    /** A count at a place the caller cannot see does not exist for them - the same answer as an unknown id. */
    private void requireReadable(StockCount count) {
        if (!access.canSee(point(count.getLocationId()))) {
            throw notFound(count.getId());
        }
    }

    private static DomainException notFound(UUID id) {
        return DomainException.notFound(COUNT_NOT_FOUND, "stock count", id);
    }

    private static DomainException locationNotVisible(UUID id) {
        return DomainException.notFound(LOCATION_NOT_FOUND, "location", id);
    }
}
