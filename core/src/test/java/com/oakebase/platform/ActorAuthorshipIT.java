package com.oakebase.platform;

import com.oakebase.platform.api.security.PrincipalType;
import com.oakebase.platform.api.security.TokenIssuer;
import com.oakebase.support.AbstractIntegrationTest;
import com.oakebase.support.TestIdentities;
import com.oakebase.support.UniqueCode;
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

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/**
 * Who did it (core plan 33): the signed-in person is written to {@code created_by} / {@code updated_by}, read back from
 * the table with raw SQL, and the journal entry's response carries the poster.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@DisplayName("author on records")
class ActorAuthorshipIT extends AbstractIntegrationTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private TokenIssuer tokens;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private ObjectMapper json;

    private String bearerOf(UUID account) {
        return "Bearer " + tokens.issue(PrincipalType.STAFF, account);
    }

    private JsonNode body(MvcResult result) throws Exception {
        return json.readTree(result.getResponse().getContentAsString());
    }

    @Test
    @DisplayName("a master-data row records who created it, and a later change by someone else moves only updated_by")
    void createdByStaysUpdatedByMoves() throws Exception {
        UUID creator = TestIdentities.superAdmin(jdbc);
        UUID editor = TestIdentities.superAdmin(jdbc);

        MvcResult created = mvc.perform(post("/api/v1/customers")
                        .header(HttpHeaders.AUTHORIZATION, bearerOf(creator))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"organizationId":"%s","code":"%s","name":"Rahim General Store"}
                                """.formatted(TestIdentities.MAIN_ORGANIZATION, UniqueCode.of("AUTH"))))
                .andReturn();
        assertThat(created.getResponse().getStatus()).as(created.getResponse().getContentAsString()).isEqualTo(201);
        UUID id = UUID.fromString(body(created).get("id").stringValue());

        assertThat(authors("customer.customer", id)).isEqualTo(creator + "/" + creator);

        MvcResult updated = mvc.perform(put("/api/v1/customers/" + id)
                        .header(HttpHeaders.AUTHORIZATION, bearerOf(editor))
                        .header(HttpHeaders.IF_MATCH, "\"0\"")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"Rahim Bazar","source":"MANUAL"}
                                """))
                .andReturn();
        assertThat(updated.getResponse().getStatus()).as(updated.getResponse().getContentAsString()).isEqualTo(200);

        assertThat(authors("customer.customer", id)).isEqualTo(creator + "/" + editor);
    }

    @Test
    @DisplayName("a journal entry's response carries the person who posted it, and so does its row")
    void journalEntryShowsThePoster() throws Exception {
        UUID poster = TestIdentities.superAdmin(jdbc);
        UUID organization = TestIdentities.organization(jdbc, "ATH");
        UUID year = jdbc.queryForObject("""
                INSERT INTO accounting.fiscal_year (organization_id, label, starts_on, ends_on)
                VALUES (?, 'T', DATE '2026-07-01', DATE '2027-06-30') RETURNING id
                """, UUID.class, organization);
        jdbc.update("INSERT INTO accounting.fiscal_period (fiscal_year_id, period_no, starts_on, ends_on) "
                + "VALUES (?, 1, DATE '2026-07-01', DATE '2027-06-30')", year);
        UUID bank = account(organization, "1120", "Bank", "ASSET", "DEBIT");
        UUID revenue = account(organization, "4100", "Sales Revenue", "INCOME", "CREDIT");

        MvcResult posted = mvc.perform(post("/api/v1/journal-entries")
                        .header(HttpHeaders.AUTHORIZATION, bearerOf(poster))
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"organizationId":"%s","occurredAt":"2026-08-01T10:00:00Z","memo":"m","lines":[
                                {"accountId":"%s","debit":100},{"accountId":"%s","credit":100}]}
                                """.formatted(organization, bank, revenue)))
                .andReturn();
        assertThat(posted.getResponse().getStatus()).as(posted.getResponse().getContentAsString()).isEqualTo(201);
        JsonNode entry = body(posted);
        assertThat(entry.get("createdBy").stringValue()).isEqualTo(poster.toString());

        UUID id = UUID.fromString(entry.get("id").stringValue());
        assertThat(jdbc.queryForObject("SELECT created_by FROM accounting.journal_entry WHERE id = ?", UUID.class, id))
                .isEqualTo(poster);

        MvcResult fetched = mvc.perform(get("/api/v1/journal-entries/" + id)
                .header(HttpHeaders.AUTHORIZATION, bearerOf(poster))).andReturn();
        assertThat(body(fetched).get("createdBy").stringValue()).isEqualTo(poster.toString());
    }

    @Test
    @DisplayName("a row written with nobody signed in has no author")
    void noCallerNoAuthor() {
        UUID id = jdbc.queryForObject("""
                INSERT INTO customer.customer (organization_id, code, name)
                VALUES (?, ?, 'Raw') RETURNING id
                """, UUID.class, TestIdentities.MAIN_ORGANIZATION, UniqueCode.of("RAW"));

        assertThat(authors("customer.customer", id)).isEqualTo("null/null");
    }

    private UUID account(UUID organization, String code, String name, String type, String normal) {
        return jdbc.queryForObject("""
                INSERT INTO accounting.account (organization_id, code, name, account_type, normal_balance)
                VALUES (?, ?, ?, ?, ?) RETURNING id
                """, UUID.class, organization, code, name, type, normal);
    }

    private String authors(String table, UUID id) {
        return jdbc.queryForObject("SELECT coalesce(created_by::text, 'null') || '/' || coalesce(updated_by::text, 'null') FROM " + table + " WHERE id = ?",
                String.class, id);
    }
}
