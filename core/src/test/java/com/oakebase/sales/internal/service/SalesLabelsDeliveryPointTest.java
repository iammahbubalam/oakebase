package com.oakebase.sales.internal.service;

import com.oakebase.catalog.api.query.ProductQuery;
import com.oakebase.catalog.api.query.UomQuery;
import com.oakebase.customer.api.query.CustomerQuery;
import com.oakebase.customer.api.view.DeliveryPointView;
import com.oakebase.organization.api.query.LocationQuery;
import com.oakebase.platform.api.security.AuthorizationService;
import com.oakebase.platform.api.security.ScopeRef;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Core plan 31, section 6: a customer's map point is shown only to a caller who may read customers in <em>every</em>
 * organization the page names - never decided by whichever organization happened to be named last. No Spring: the
 * collaborators are interfaces, faked with dynamic proxies (the project does not use a mocking library).
 */
@DisplayName("SalesLabels: who gets delivery points")
class SalesLabelsDeliveryPointTest {

    private final UUID readable = UUID.randomUUID();
    private final UUID unreadable = UUID.randomUUID();
    private final UUID customer = UUID.randomUUID();
    private int pointLookups;

    @SuppressWarnings("unchecked")
    private <T> T fake(Class<T> type, java.util.function.BiFunction<String, Object[], Object> answer) {
        return (T) Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type},
                (proxy, method, args) -> answer.apply(method.getName(), args == null ? new Object[0] : args));
    }

    private SalesLabels labels() {
        CustomerQuery customers = fake(CustomerQuery.class, (name, args) -> switch (name) {
            case "summariesOf" -> Map.of();
            case "deliveryPointsOf" -> {
                pointLookups++;
                yield Map.of(customer, new DeliveryPointView(new BigDecimal("23.78"), new BigDecimal("90.41")));
            }
            default -> throw new UnsupportedOperationException(name);
        });
        ProductQuery products = fake(ProductQuery.class, (name, args) -> Map.of());
        UomQuery uoms = fake(UomQuery.class, (name, args) -> Map.of());
        LocationQuery locations = fake(LocationQuery.class, (name, args) -> Map.of());
        AuthorizationService authorization = fake(AuthorizationService.class, (name, args) -> {
            if (name.equals("hasCode")) {
                return "CUSTOMER.READ".equals(args[0]) && ScopeRef.organization(readable).equals(args[1]);
            }
            throw new UnsupportedOperationException(name);
        });
        return new SalesLabels(customers, products, uoms, locations, authorization);
    }

    private SalesLabels.Labels resolve(UUID... organizations) {
        SalesLabels.Request request = labels().request().customer(customer);
        for (UUID organization : organizations) {
            request.deliveryPoints(organization);
        }
        return request.resolve();
    }

    @Test
    @DisplayName("a caller who may read customers in the page's organization gets the point")
    void readableOrganization() {
        assertThat(resolve(readable).deliveryPoint(customer)).isNotNull();
        assertThat(pointLookups).isEqualTo(1);
    }

    @Test
    @DisplayName("a caller who may not read customers there gets none, and the lookup is not even made")
    void unreadableOrganization() {
        assertThat(resolve(unreadable).deliveryPoint(customer)).isNull();
        assertThat(pointLookups).isZero();
    }

    @Test
    @DisplayName("a page that names a second organization the caller may not read withholds the points of the whole page, whichever was named last")
    void mixedOrganizationsNeedBoth() {
        assertThat(resolve(readable, unreadable).deliveryPoint(customer)).isNull();
        assertThat(resolve(unreadable, readable).deliveryPoint(customer)).isNull();
        assertThat(pointLookups).isZero();
    }

    @Test
    @DisplayName("not asking for points never looks them up, whatever the caller may read")
    void notRequested() {
        SalesLabels.Labels labels = labels().request().customer(customer).resolve();
        assertThat(labels.deliveryPoint(customer)).isNull();
        assertThat(pointLookups).isZero();
    }
}
