package com.oakebase.sales;

import com.oakebase.platform.api.security.PrincipalType;
import com.oakebase.platform.api.security.TokenIssuer;
import com.oakebase.support.AbstractIntegrationTest;
import com.oakebase.support.TestIdentities;
import com.oakebase.support.UniqueCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/**
 * Core plan 31, section 6: a customer's map point is address data, and the address is {@code CUSTOMER.READ}'s. A person who
 * can read the sales documents of a shop (a cashier, a driver) but not the customers must see the delivery list without the
 * pin; with {@code CUSTOMER.READ} too, the pin is there. Raw SQL, one actor per row.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@DisplayName("who sees a delivery point")
class DeliveryPointVisibilityIT extends AbstractIntegrationTest {

    @Autowired
    private MockMvc mvc;
    @Autowired
    private TokenIssuer tokens;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private ObjectMapper json;

    private UUID organization;
    private UUID shop;
    private String salesOnly;
    private String salesAndCustomers;
    private String customersOnly;

    @BeforeEach
    void seed() {
        organization = TestIdentities.organization(jdbc, "DV");
        shop = TestIdentities.location(jdbc, organization, "S", null, null, "STORE", "SELL", "HOLD_STOCK");
        UUID uom = jdbc.queryForObject("INSERT INTO catalog.uom (code, name) VALUES (?, 'Litre') RETURNING id", UUID.class, UniqueCode.of("L"));
        UUID product = jdbc.queryForObject("INSERT INTO catalog.product (organization_id, code, name, base_uom_id) VALUES (?, ?, 'Milk', ?) RETURNING id",
                UUID.class, organization, UniqueCode.of("M"), uom);
        UUID customer = jdbc.queryForObject("INSERT INTO customer.customer (organization_id, code, name) VALUES (?, ?, 'C') RETURNING id",
                UUID.class, organization, UniqueCode.of("C"));
        jdbc.update("""
                INSERT INTO customer.customer_address (customer_id, address_type, is_default, latitude, longitude, point_source, point_set_at)
                VALUES (?, 'SHIPPING', true, 23.7806, 90.4150, 'MANUAL', now())
                """, customer);
        UUID template = jdbc.queryForObject("""
                INSERT INTO sales.recurring_order_template (organization_id, location_id, customer_id, starts_on)
                VALUES (?, ?, ?, DATE '2029-12-01') RETURNING id
                """, UUID.class, organization, shop, customer);
        jdbc.update("INSERT INTO sales.recurring_order_template_slot (template_id, position, kind, product_id, uom_id, quantity) VALUES (?, 0, 'DAILY', ?, ?, 5)",
                template, product, uom);
        UUID order = jdbc.queryForObject("""
                INSERT INTO sales.sales_order (organization_id, location_id, customer_id, order_no, status, occurred_at)
                VALUES (?, ?, ?, ?, 'DRAFT', now()) RETURNING id
                """, UUID.class, organization, shop, customer, UniqueCode.of("SO"));
        jdbc.update("INSERT INTO sales.sales_order_line (sales_order_id, line_no, product_id, uom_id, ordered_quantity, entered_quantity) VALUES (?, 1, ?, ?, 2, 2)",
                order, product, uom);
        orderId = order;

        salesOnly = actor("SALES.READ");
        salesAndCustomers = actor("SALES.READ", "CUSTOMER.READ");
        customersOnly = actor("CUSTOMER.READ");
    }

    private UUID orderId;

    private String actor(String... permissions) {
        UUID account = TestIdentities.account(jdbc, "dv", organization);
        UUID role = TestIdentities.role(jdbc, "DV", "Role", organization, permissions);
        TestIdentities.assign(jdbc, account, role, "ORGANIZATION", organization);
        return "Bearer " + tokens.issue(PrincipalType.STAFF, account);
    }

    private JsonNode body(String as, String path, String... params) throws Exception {
        var request = get(path).header(HttpHeaders.AUTHORIZATION, as);
        for (int i = 0; i < params.length; i += 2) {
            request.param(params[i], params[i + 1]);
        }
        var result = mvc.perform(request).andReturn();
        assertThat(result.getResponse().getStatus()).as(path).isEqualTo(200);
        return json.readTree(result.getResponse().getContentAsString());
    }

    @Test
    @DisplayName("the order and the due list carry the pin only for a caller who may also read customers")
    void pinNeedsCustomerRead() throws Exception {
        String orderPath = "/api/v1/sales-orders/" + orderId;
        String duePath = "/api/v1/recurring-order-templates/due";

        assertThat(body(salesOnly, orderPath).get("deliveryPoint").isNull()).as("SALES.READ alone").isTrue();
        assertThat(body(salesOnly, duePath, "organizationId", organization.toString(), "date", "2030-01-07")
                .get(0).get("deliveryPoint").isNull()).isTrue();

        JsonNode order = body(salesAndCustomers, orderPath);
        assertThat(order.get("deliveryPoint").get("latitude").asDecimal()).isEqualByComparingTo("23.7806");
        JsonNode due = body(salesAndCustomers, duePath, "organizationId", organization.toString(), "date", "2030-01-07");
        assertThat(due.get(0).get("deliveryPoint").get("longitude").asDecimal()).isEqualByComparingTo("90.4150");

        // CUSTOMER.READ without SALES.READ reaches no sales document at all: the order is a hidden 404.
        var hidden = mvc.perform(get(orderPath).header(HttpHeaders.AUTHORIZATION, customersOnly)).andReturn();
        assertThat(hidden.getResponse().getStatus()).isEqualTo(404);
    }
}
