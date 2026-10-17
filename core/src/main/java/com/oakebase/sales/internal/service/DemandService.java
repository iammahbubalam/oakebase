package com.oakebase.sales.internal.service;

import com.oakebase.catalog.api.query.ProductQuery;
import com.oakebase.catalog.api.query.UomConverter;
import com.oakebase.catalog.api.view.ProductSummary;
import com.oakebase.inventory.api.query.StockAvailabilityQuery;
import com.oakebase.organization.api.query.OrganizationQuery;
import com.oakebase.organization.api.view.LocationReach;
import com.oakebase.organization.api.view.LocationRef;
import com.oakebase.platform.api.error.CommonError;
import com.oakebase.platform.api.error.DomainException;
import com.oakebase.sales.internal.domain.DeliverySlot;
import com.oakebase.sales.internal.domain.DemandQuantities;
import com.oakebase.sales.internal.domain.RecurringOrderTemplate;
import com.oakebase.sales.api.type.RecurringOrderTemplateStatus;
import com.oakebase.sales.internal.persistence.RecurringOrderTemplateRepository;
import com.oakebase.sales.internal.persistence.SalesOrderRepository;
import com.oakebase.sales.internal.web.view.DemandResponse;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Tomorrow's want, in one read (core plan 30): for a date, per place and product, how much is wanted from each source, what is
 * on the shelf, and what is short. It gathers three things that already exist and never writes:
 *
 * <ol>
 *   <li>the standing orders ({@link RecurringOrderTemplate}) due that day with no draft prepared yet - the schedule rule is
 *       the template's own {@code slotsDueOn}, not copied here;</li>
 *   <li>the orders already placed for that day, grouped in one statement;</li>
 *   <li>what each place has free, in one statement per place.</li>
 * </ol>
 *
 * <p><strong>Counted once.</strong> A standing order that has a live draft is counted as that draft, never also as a
 * subscription - the templates with a live order are excluded before their slots are read. <strong>Base unit.</strong> Slots
 * are entered in any unit; each is converted to the product's base unit through the catalog's converter, the same way an
 * order is at creation. <strong>Scope.</strong> Only the places the caller may read {@code SALES.READ} at appear; a place outside
 * that is absent, not an error (rule 16). <strong>Day.</strong> The day's bounds are the organization's own timezone.
 */
@Service
@Transactional(readOnly = true)
public class DemandService {

    /** An {@code IN ()} with nothing in it is invalid SQL; a query for "no places" is this instead. */
    private static final UUID NOTHING = new UUID(0L, 0L);

    private static final int MIN_YEAR = 2000;
    private static final int MAX_YEAR = 2200;

    private final SalesListPlaces places;
    private final RecurringOrderTemplateRepository templates;
    private final SalesOrderRepository orders;
    private final ProductQuery products;
    private final UomConverter converter;
    private final StockAvailabilityQuery availability;
    private final OrganizationQuery organizations;
    private final SalesLabels labels;
    private final Clock clock;

    DemandService(SalesListPlaces places, RecurringOrderTemplateRepository templates, SalesOrderRepository orders,
                  ProductQuery products, UomConverter converter, StockAvailabilityQuery availability,
                  OrganizationQuery organizations, SalesLabels labels, Clock clock) {
        this.places = places;
        this.templates = templates;
        this.orders = orders;
        this.products = products;
        this.converter = converter;
        this.availability = availability;
        this.organizations = organizations;
        this.labels = labels;
        this.clock = clock;
    }

    private record Key(UUID locationId, UUID productId) {
    }

    public DemandResponse demand(UUID organizationId, LocalDate date, @Nullable UUID locationId, @Nullable UUID orgUnitId) {
        if (date.getYear() < MIN_YEAR || date.getYear() > MAX_YEAR) {
            // Not a plannable day, and the end of the calendar would overflow the day arithmetic below.
            throw new DomainException(CommonError.VALIDATION_FAILED,
                    "date must be between the years " + MIN_YEAR + " and " + MAX_YEAR + ".");
        }
        LocationReach reach = places.readableLocations(organizationId, locationId, orgUnitId);
        if (reach.isEmpty()) {
            return new DemandResponse(date, organizationId, clock.instant(), List.of(), List.of(),
                    new DemandResponse.Preparable(0));
        }

        Map<Key, DemandQuantities> demand = new LinkedHashMap<>();
        int preparable = addSubscriptions(demand, organizationId, date, reach);
        addOrders(demand, organizationId, date, reach);

        return respond(organizationId, date, demand, preparable);
    }

    // ---------------------------------------------------------------- the three sources

    /** Standing orders due on {@code date} with no live draft; returns how many such templates there are. */
    private int addSubscriptions(Map<Key, DemandQuantities> demand, UUID organizationId, LocalDate date, LocationReach reach) {
        record Due(RecurringOrderTemplate template, List<DeliverySlot> slots) {
        }
        // Only the standing orders of the places the caller reads: a shop manager's request must not pay for every
        // subscriber in the company.
        List<RecurringOrderTemplate> candidates = reach.all()
                ? templates.findWithSlots(organizationId, RecurringOrderTemplateStatus.ACTIVE)
                : templates.findWithSlotsAt(organizationId, RecurringOrderTemplateStatus.ACTIVE, reach.ids());
        List<Due> due = candidates.stream()
                .filter(template -> reach.contains(template.getLocationId()))
                .map(template -> new Due(template, template.slotsDueOn(date)))
                .filter(entry -> !entry.slots().isEmpty())
                .toList();
        if (due.isEmpty()) {
            return 0;
        }
        // A template that already has a draft is that draft's demand; counting its slots again would double it.
        Set<UUID> prepared = Set.copyOf(orders.liveTemplateIds(
                due.stream().map(entry -> entry.template().getId()).toList(), date));
        List<Due> unprepared = due.stream().filter(entry -> !prepared.contains(entry.template().getId())).toList();

        Map<UUID, UUID> baseUoms = products.baseUomsOf(unprepared.stream()
                .flatMap(entry -> entry.slots().stream()).map(DeliverySlot::getProductId).collect(Collectors.toSet()));
        // Slots are entered in any unit: gather the distinct quantities of each (product, unit) and convert them together,
        // one conversion lookup per pair however many subscribers there are.
        record Pair(UUID productId, UUID uomId) {
        }
        Map<Pair, Set<BigDecimal>> entered = new HashMap<>();
        for (Due entry : unprepared) {
            for (DeliverySlot slot : entry.slots()) {
                if (baseUoms.get(slot.getProductId()) == null) {
                    throw new IllegalStateException("standing order slot references missing product " + slot.getProductId());
                }
                entered.computeIfAbsent(new Pair(slot.getProductId(), slot.getUomId()), k -> new HashSet<>()).add(slot.getQuantity());
            }
        }
        Map<Pair, Map<BigDecimal, BigDecimal>> inBase = new HashMap<>();
        entered.forEach((pair, quantities) -> inBase.put(pair,
                converter.convertAll(pair.productId(), quantities, pair.uomId(), baseUoms.get(pair.productId()))));
        for (Due entry : unprepared) {
            for (DeliverySlot slot : entry.slots()) {
                BigDecimal base = inBase.get(new Pair(slot.getProductId(), slot.getUomId())).get(slot.getQuantity());
                demand.merge(new Key(entry.template().getLocationId(), slot.getProductId()),
                        DemandQuantities.ofSubscription(base), DemandQuantities::plus);
            }
        }
        return unprepared.size();
    }

    private void addOrders(Map<Key, DemandQuantities> demand, UUID organizationId, LocalDate date, LocationReach reach) {
        ZoneId zone = organizations.timezoneOf(organizationId);
        Instant dayStart = date.atStartOfDay(zone).toInstant();
        Instant dayEnd = date.plusDays(1).atStartOfDay(zone).toInstant();
        Set<UUID> placeIds = reach.all() ? Set.of(NOTHING) : reach.ids();
        orders.demandFor(organizationId, reach.all(), placeIds, date, dayStart, dayEnd).forEach(row ->
                demand.merge(new Key(row.getLocationId(), row.getProductId()),
                        DemandQuantities.ofOrders(row.getDrafted(), row.getCommitted()), DemandQuantities::plus));
    }

    // ---------------------------------------------------------------- the answer

    private DemandResponse respond(UUID organizationId, LocalDate date, Map<Key, DemandQuantities> demand, int preparable) {
        if (demand.isEmpty()) {
            return new DemandResponse(date, organizationId, clock.instant(), List.of(), List.of(),
                    new DemandResponse.Preparable(preparable));
        }
        Set<UUID> productIds = demand.keySet().stream().map(Key::productId).collect(Collectors.toSet());
        Map<UUID, UUID> baseUoms = products.baseUomsOf(productIds);

        SalesLabels.Request request = labels.request();
        demand.keySet().forEach(key -> request.location(key.locationId()).product(key.productId()));
        baseUoms.values().forEach(request::uom);
        SalesLabels.Labels names = request.resolve();

        // What each place has free: one statement per place, for every product wanted there.
        Map<UUID, Set<UUID>> productsByPlace = new HashMap<>();
        demand.keySet().forEach(key -> productsByPlace.computeIfAbsent(key.locationId(), k -> new HashSet<>()).add(key.productId()));
        Map<Key, BigDecimal> free = new HashMap<>();
        productsByPlace.forEach((place, wanted) -> availability.availableAcrossBatches(place, wanted)
                .forEach((product, quantity) -> free.put(new Key(place, product), quantity)));

        List<DemandResponse.Row> rows = demand.entrySet().stream()
                .map(entry -> row(entry.getKey(), entry.getValue(), free.getOrDefault(entry.getKey(), BigDecimal.ZERO),
                        baseUoms, names))
                .sorted(Comparator.comparing((DemandResponse.Row row) -> row.location().code().value())
                        .thenComparing(row -> row.product().code().value()))
                .toList();
        return new DemandResponse(date, organizationId, clock.instant(), rows, totals(rows),
                new DemandResponse.Preparable(preparable));
    }

    private static DemandResponse.Row row(Key key, DemandQuantities quantities, BigDecimal available,
                                          Map<UUID, UUID> baseUoms, SalesLabels.Labels names) {
        LocationRef place = names.location(key.locationId());
        ProductSummary product = names.product(key.productId());
        return new DemandResponse.Row(place, product, names.uom(baseUoms.get(key.productId())),
                quantities.subscription(), quantities.drafted(), quantities.committed(), quantities.needsStock(),
                available, quantities.shortfall(available));
    }

    private static List<DemandResponse.Total> totals(List<DemandResponse.Row> rows) {
        Map<UUID, List<DemandResponse.Row>> byProduct = rows.stream()
                .collect(Collectors.groupingBy(row -> row.product().id(), LinkedHashMap::new, Collectors.toList()));
        return byProduct.values().stream().map(group -> {
            DemandResponse.Row first = group.getFirst();
            return new DemandResponse.Total(first.product(), first.baseUom(),
                    sum(group, DemandResponse.Row::subscription), sum(group, DemandResponse.Row::drafted),
                    sum(group, DemandResponse.Row::committed), sum(group, DemandResponse.Row::needsStock),
                    sum(group, DemandResponse.Row::shortfall));
        }).sorted(Comparator.comparing(total -> total.product().code().value())).toList();
    }

    private static BigDecimal sum(List<DemandResponse.Row> rows, java.util.function.Function<DemandResponse.Row, BigDecimal> field) {
        return rows.stream().map(field).reduce(BigDecimal.ZERO, BigDecimal::add);
    }
}
