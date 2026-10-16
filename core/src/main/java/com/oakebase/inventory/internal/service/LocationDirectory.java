package com.oakebase.inventory.internal.service;

import com.oakebase.inventory.api.view.StockAvailabilityView;
import com.oakebase.inventory.api.view.LocationOptionView;
import com.oakebase.organization.api.query.LocationQuery;
import com.oakebase.organization.api.type.LocationCapability;
import com.oakebase.organization.api.view.LocationView;
import com.oakebase.platform.api.web.SearchText;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/**
 * Where stock can be, and how much (core plan 23). The picker behind "send to / ask from", and the
 * availability read a location consults before asking a location for stock.
 *
 * <p>Visibility is {@link InventoryLocations}: the places the caller holds an inventory permission at,
 * plus — for anyone who may request stock anywhere in the organization — every other place stock could
 * be requested from. A person with neither gets an empty list, the answer an organization with no places
 * gives (rule 16).
 */
@Service
@Transactional(readOnly = true)
public class LocationDirectory {

    private final LocationQuery locations;
    private final InventoryLocations access;
    private final InventoryService inventory;
    private final JdbcTemplate jdbc;

    LocationDirectory(LocationQuery locations, InventoryLocations access, InventoryService inventory,
                      JdbcTemplate jdbc) {
        this.locations = locations;
        this.access = access;
        this.inventory = inventory;
        this.jdbc = jdbc;
    }

    /** Active locations able to hold stock that the caller may see, by code. */
    public List<LocationOptionView> list(UUID organizationId, @Nullable String q) {
        String search = SearchText.normalize(q);
        return visible(organizationId).stream()
                .filter(matches(search))
                .map(LocationDirectory::toView)
                .toList();
    }

    /**
     * Per place the caller may see, how much of the product it holds that could be issued: on hand,
     * held for orders, and the difference, counting only batches that are active. Places with nothing
     * are left out — the answer to "where can I ask?" is where there is something.
     */
    public List<StockAvailabilityView> availability(UUID organizationId, UUID productId) {
        Map<UUID, LocationView> places = visible(organizationId).stream()
                .collect(Collectors.toMap(LocationView::id, point -> point));
        if (places.isEmpty()) {
            return List.of();   // before the product check: a caller who sees nothing learns nothing about products
        }
        inventory.requireProductInOrganization(productId, organizationId);
        String ids = String.join(",", places.keySet().stream().map(UUID::toString).toList());
        List<StockAvailabilityView> rows = jdbc.query(AVAILABILITY_SQL, (rs, _) -> {
            LocationView point = places.get(rs.getObject("location_id", UUID.class));
            BigDecimal onHand = rs.getBigDecimal("on_hand");
            BigDecimal reserved = rs.getBigDecimal("reserved");
            return new StockAvailabilityView(toView(point), onHand, reserved, rs.getBigDecimal("available"));
        }, productId, ids);
        return rows.stream().sorted(java.util.Comparator.comparing(row -> row.location().code().value())).toList();
    }

    private List<LocationView> visible(UUID organizationId) {
        List<LocationView> all = locations.findByOrganization(organizationId).stream()
                .filter(point -> point.status().isActive() && point.can(LocationCapability.HOLD_STOCK)).toList();
        if (access.mayRequestAnywhere(organizationId)) {
            return all;
        }
        Set<UUID> mine = access.visibleLocations(organizationId);
        return mine == null ? all : all.stream().filter(point -> mine.contains(point.id())).toList();
    }

    private static Predicate<LocationView> matches(@Nullable String search) {
        return point -> search == null
                || point.code().value().toLowerCase(java.util.Locale.ROOT).startsWith(search)
                || point.name().toLowerCase(java.util.Locale.ROOT).contains(search);
    }

    private static LocationOptionView toView(LocationView point) {
        return new LocationOptionView(point.id(), point.code(), point.name(), point.typeCode(),
                point.address(), point.phone(), point.email());
    }

    /**
     * A batch row exists only for a batch-tracked product's batches (the nil batch has none), so the
     * outer join keeps untracked stock and the filter drops expired or blocked batches.
     */
    private static final String AVAILABILITY_SQL = """
            SELECT b.location_id,
                   SUM(b.quantity_on_hand) AS on_hand,
                   SUM(b.quantity_reserved) AS reserved,
                   SUM(GREATEST(b.quantity_on_hand - b.quantity_reserved, 0)) AS available
            FROM inventory.stock_balance b
            LEFT JOIN inventory.batch bt ON bt.id = b.batch_id
            WHERE b.product_id = ?
              AND b.location_id::text = ANY (string_to_array(?, ','))
              AND (bt.id IS NULL OR bt.status = 'ACTIVE')
            GROUP BY b.location_id
            HAVING SUM(GREATEST(b.quantity_on_hand - b.quantity_reserved, 0)) > 0
            """;
}
