package com.oakebase.accounting;

import com.oakebase.platform.api.security.PrincipalType;
import com.oakebase.platform.api.security.TokenIssuer;
import com.oakebase.support.AbstractIntegrationTest;
import com.oakebase.support.TestIdentities;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * Core plan 25d: where and who are stamped on every journal line, never looked up later (rule 19).
 *
 * <p>A shop's takings and a region's costs are sums over lines, so the tags live there: set from the posting
 * command, validated before they reach an append-only row that can never be corrected, derived from the
 * location when the caller names no org unit, copied by a reversal, and filterable on the list. The organization
 * tree is raw SQL so the tags are asserted against rows the services did not write.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@DisplayName("journal tags")
class JournalTagsIT extends AbstractIntegrationTest {

    @Autowired
    private MockMvc mvc;
    @Autowired
    private TokenIssuer tokens;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private ObjectMapper json;

    private String bearer;
    private UUID organization;
    private UUID region;       // org unit, top
    private UUID area;         // org unit under the region
    private UUID otherUnit;    // org unit elsewhere
    private UUID shop;         // location run by the area
    private UUID plainShop;    // location with no org unit at all
    private UUID bank;
    private UUID revenue;

    @BeforeEach
    void seed() {
        bearer = "Bearer " + tokens.issue(PrincipalType.STAFF, TestIdentities.superAdmin(jdbc));
        organization = TestIdentities.organization(jdbc, "JTG");
        UUID year = jdbc.queryForObject("""
                INSERT INTO accounting.fiscal_year (organization_id, label, starts_on, ends_on)
                VALUES (?, '2026-2027', DATE '2026-07-01', DATE '2027-06-30') RETURNING id
                """, UUID.class, organization);
        jdbc.update("INSERT INTO accounting.fiscal_period (fiscal_year_id, period_no, starts_on, ends_on) "
                + "VALUES (?, 1, DATE '2026-07-01', DATE '2027-06-30')", year);
        bank = account("1120", "Bank", "ASSET", "DEBIT");
        revenue = account("4100", "Sales Revenue", "INCOME", "CREDIT");

        region = TestIdentities.orgUnit(jdbc, organization, "RG", null);
        area = TestIdentities.orgUnit(jdbc, organization, "AR", region);
        otherUnit = TestIdentities.orgUnit(jdbc, organization, "OT", null);
        shop = TestIdentities.location(jdbc, organization, "SH", null, area, "STORE", "HOLD_STOCK", "SELL");
        plainShop = TestIdentities.location(jdbc, organization, "PL", null, null, "STORE", "HOLD_STOCK", "SELL");
    }

    private UUID account(String code, String name, String type, String normal) {
        return jdbc.queryForObject("""
                INSERT INTO accounting.account (organization_id, code, name, account_type, normal_balance)
                VALUES (?, ?, ?, ?, ?) RETURNING id
                """, UUID.class, organization, code, name, type, normal);
    }

    // ------------------------------------------------------------------ stamping

    @Test
    @DisplayName("a location stamps itself and the org unit that answers for it onto every line")
    void locationAndDerivedOrgUnit() throws Exception {
        JsonNode entry = postEntry(shop, null, "2026-08-01T10:00:00Z");

        assertThat(entry.has("locationId")).as("the entry itself carries no tag; its lines do").isFalse();
        for (JsonNode line : entry.get("lines")) {
            assertThat(line.get("locationId").stringValue()).isEqualTo(shop.toString());
            assertThat(line.get("orgUnitId").stringValue()).isEqualTo(area.toString());
        }
        assertThat(tags(entry.get("id").stringValue())).containsExactly(shop + "/" + area, shop + "/" + area);
    }

    @Test
    @DisplayName("an org unit the caller names wins over the location's own")
    void explicitOrgUnitWins() throws Exception {
        JsonNode entry = postEntry(shop, otherUnit, "2026-08-01T10:00:00Z");
        assertThat(tags(entry.get("id").stringValue())).containsExactly(shop + "/" + otherUnit, shop + "/" + otherUnit);
    }

    @Test
    @DisplayName("no location is untagged; a location nobody runs has a location tag and no org unit")
    void absentTagsStayAbsent() throws Exception {
        JsonNode headOffice = postEntry(null, null, "2026-08-01T10:00:00Z");
        assertThat(tags(headOffice.get("id").stringValue())).containsExactly("null/null", "null/null");

        JsonNode plain = postEntry(plainShop, null, "2026-08-02T10:00:00Z");
        assertThat(tags(plain.get("id").stringValue())).containsExactly(plainShop + "/null", plainShop + "/null");

        JsonNode onlyUnit = postEntry(null, area, "2026-08-03T10:00:00Z");
        assertThat(tags(onlyUnit.get("id").stringValue())).containsExactly("null/" + area, "null/" + area);
    }

    @Test
    @DisplayName("a reorganization changes only what is posted afterwards: old lines keep the org unit they were posted with")
    void stampsAreNotLookedUp() throws Exception {
        JsonNode before = postEntry(shop, null, "2026-08-01T10:00:00Z");
        jdbc.update("UPDATE organization.location SET operated_by_org_unit_id = ? WHERE id = ?", otherUnit, shop);
        JsonNode after = postEntry(shop, null, "2026-08-02T10:00:00Z");

        assertThat(tags(before.get("id").stringValue())).containsOnly(shop + "/" + area);
        assertThat(tags(after.get("id").stringValue())).containsOnly(shop + "/" + otherUnit);
        // The same GET today still says what was true when it was posted.
        JsonNode fetched = fetch(before.get("id").stringValue());
        assertThat(fetched.get("lines").get(0).get("orgUnitId").stringValue()).isEqualTo(area.toString());
    }

    @Test
    @DisplayName("a reversal copies the original's tags line for line, so profit by shop nets to zero")
    void reversalKeepsTags() throws Exception {
        JsonNode original = postEntry(shop, null, "2026-08-01T10:00:00Z");
        MvcResult reversed = mvc.perform(post("/api/v1/journal-entries/" + original.get("id").stringValue() + "/reverse")
                .header(HttpHeaders.AUTHORIZATION, bearer).header("Idempotency-Key", UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON).content("{\"occurredAt\":\"2026-08-05T10:00:00Z\"}"))
                .andReturn();
        assertThat(reversed.getResponse().getStatus()).as(reversed.getResponse().getContentAsString()).isEqualTo(201);
        String reversalId = json.readTree(reversed.getResponse().getContentAsString()).get("id").stringValue();

        assertThat(tags(reversalId)).containsOnly(shop + "/" + area);
        BigDecimal net = jdbc.queryForObject("""
                SELECT coalesce(sum(credit - debit), 0) FROM accounting.journal_line
                WHERE location_id = ? AND account_id = ?
                """, BigDecimal.class, shop, revenue);
        assertThat(net).as("revenue at the shop after a sale and its reversal").isEqualByComparingTo("0");
    }

    // ------------------------------------------------------------------ refusals

    @Test
    @DisplayName("a location that is unknown, foreign, archived or the transit location is refused and nothing is written")
    void badLocationsRefused() throws Exception {
        UUID otherOrganization = TestIdentities.organization(jdbc, "JTX");
        UUID foreign = TestIdentities.locationOf(jdbc, "STORE", otherOrganization, "F", "Foreign", null, false);
        UUID archived = TestIdentities.locationOf(jdbc, "STORE", organization, "OLD", "Closed", "ARCHIVED", false);
        UUID transit = TestIdentities.transitLocation(jdbc, organization);

        for (UUID bad : List.of(UUID.randomUUID(), foreign, archived, transit)) {
            MvcResult result = rawPost(bad, null, "2026-08-01T10:00:00Z");
            assertThat(result.getResponse().getStatus()).as("location " + bad).isEqualTo(422);
            assertThat(code(result)).isEqualTo("ACCOUNTING.LOCATION_NOT_FOUND");
        }
        assertThat(entryCount()).isZero();
    }

    @Test
    @DisplayName("an org unit that is unknown, foreign or archived is refused")
    void badOrgUnitsRefused() throws Exception {
        UUID otherOrganization = TestIdentities.organization(jdbc, "JTY");
        UUID foreign = TestIdentities.orgUnit(jdbc, otherOrganization, "FU", null);
        UUID archived = TestIdentities.orgUnit(jdbc, organization, "AU", null);
        jdbc.update("UPDATE organization.org_unit SET status = 'ARCHIVED' WHERE id = ?", archived);

        for (UUID bad : List.of(UUID.randomUUID(), foreign, archived)) {
            MvcResult result = rawPost(null, bad, "2026-08-01T10:00:00Z");
            assertThat(result.getResponse().getStatus()).as("org unit " + bad).isEqualTo(422);
            assertThat(code(result)).isEqualTo("ACCOUNTING.ORG_UNIT_NOT_FOUND");
        }
        assertThat(entryCount()).isZero();
    }

    // ------------------------------------------------------------------ filters and the report

    @Test
    @DisplayName("the list filters by location, and by org unit including every unit beneath it")
    void listFilters() throws Exception {
        UUID atShop = id(postEntry(shop, null, "2026-08-01T10:00:00Z"));
        UUID atPlain = id(postEntry(plainShop, null, "2026-08-02T10:00:00Z"));
        UUID atOther = id(postEntry(null, otherUnit, "2026-08-03T10:00:00Z"));
        UUID headOffice = id(postEntry(null, null, "2026-08-04T10:00:00Z"));

        assertThat(listIds("locationId", shop.toString())).containsExactly(atShop);
        assertThat(listIds("locationId", plainShop.toString())).containsExactly(atPlain);
        assertThat(listIds("orgUnitId", area.toString())).as("the area").containsExactly(atShop);
        assertThat(listIds("orgUnitId", region.toString())).as("the region includes its area's entries")
                .containsExactly(atShop);
        assertThat(listIds("orgUnitId", otherUnit.toString())).containsExactly(atOther);
        assertThat(listIds("orgUnitId", UUID.randomUUID().toString())).as("an unknown unit matches nothing").isEmpty();
        assertThat(listIds()).containsExactlyInAnyOrder(atShop, atPlain, atOther, headOffice);
    }

    @Test
    @DisplayName("profit by org unit is one GROUP BY on the lines")
    void sumByOrgUnit() throws Exception {
        postEntry(shop, null, "2026-08-01T10:00:00Z");
        postEntry(shop, null, "2026-08-02T10:00:00Z");
        postEntry(null, otherUnit, "2026-08-03T10:00:00Z");

        Map<String, BigDecimal> byUnit = new java.util.HashMap<>();
        jdbc.query("""
                SELECT org_unit_id::text AS unit, sum(credit - debit) AS income FROM accounting.journal_line l
                JOIN accounting.journal_entry e ON e.id = l.journal_entry_id
                WHERE e.organization_id = ? AND l.account_id = ? GROUP BY org_unit_id
                """, rs -> {
                    byUnit.put(rs.getString("unit"), rs.getBigDecimal("income"));
                }, organization, revenue);
        assertThat(byUnit.get(area.toString())).isEqualByComparingTo("200");
        assertThat(byUnit.get(otherUnit.toString())).isEqualByComparingTo("100");
    }

    // ------------------------------------------------------------------ helpers

    private JsonNode postEntry(UUID location, UUID orgUnit, String occurredAt) throws Exception {
        MvcResult result = rawPost(location, orgUnit, occurredAt);
        assertThat(result.getResponse().getStatus()).as(result.getResponse().getContentAsString()).isEqualTo(201);
        return json.readTree(result.getResponse().getContentAsString());
    }

    private MvcResult rawPost(UUID location, UUID orgUnit, String occurredAt) throws Exception {
        List<String> head = new ArrayList<>(List.of("\"organizationId\":\"" + organization + "\"",
                "\"occurredAt\":\"" + occurredAt + "\""));
        if (location != null) {
            head.add("\"locationId\":\"" + location + "\"");
        }
        if (orgUnit != null) {
            head.add("\"orgUnitId\":\"" + orgUnit + "\"");
        }
        String body = "{" + String.join(",", head) + ",\"lines\":[{\"accountId\":\"" + bank + "\",\"debit\":100},"
                + "{\"accountId\":\"" + revenue + "\",\"credit\":100}]}";
        return mvc.perform(post("/api/v1/journal-entries").header(HttpHeaders.AUTHORIZATION, bearer)
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON).content(body)).andReturn();
    }

    private JsonNode fetch(String id) throws Exception {
        MvcResult result = mvc.perform(get("/api/v1/journal-entries/" + id)
                .header(HttpHeaders.AUTHORIZATION, bearer)).andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        return json.readTree(result.getResponse().getContentAsString());
    }

    private List<UUID> listIds(String... filters) throws Exception {
        var request = get("/api/v1/journal-entries").header(HttpHeaders.AUTHORIZATION, bearer)
                .param("organizationId", organization.toString());
        for (int i = 0; i < filters.length; i += 2) {
            request.param(filters[i], filters[i + 1]);
        }
        MvcResult result = mvc.perform(request).andReturn();
        assertThat(result.getResponse().getStatus()).as(result.getResponse().getContentAsString()).isEqualTo(200);
        return json.readTree(result.getResponse().getContentAsString()).get("items").valueStream()
                .map(node -> UUID.fromString(node.get("id").stringValue())).toList();
    }

    private static UUID id(JsonNode entry) {
        return UUID.fromString(entry.get("id").stringValue());
    }

    /** {@code location/orgUnit} for each line of the entry, straight from the table; {@code null} written as the word. */
    private List<String> tags(String entryId) {
        return jdbc.queryForList("""
                SELECT coalesce(location_id::text, 'null') || '/' || coalesce(org_unit_id::text, 'null')
                FROM accounting.journal_line WHERE journal_entry_id = ?::uuid ORDER BY line_no
                """, String.class, entryId);
    }

    private int entryCount() {
        return jdbc.queryForObject("SELECT count(*) FROM accounting.journal_entry WHERE organization_id = ?",
                Integer.class, organization);
    }

    private String code(MvcResult result) throws Exception {
        return json.readTree(result.getResponse().getContentAsString()).path("code").stringValue();
    }

}
