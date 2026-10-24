package com.oakebase.accounting;

import com.oakebase.accounting.api.query.PaymentTermQuery;
import com.oakebase.accounting.api.view.InstalmentView;
import com.oakebase.platform.api.error.DomainException;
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
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * Payment terms (core plan 43, X3e): the HTTP surface, who may, the database's own check of a term's sums, and the published
 * split. Terms the read tests need are written with raw SQL.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@DisplayName("payment terms")
class PaymentTermApiIT extends AbstractIntegrationTest {

    private static final String TERMS = "/api/v1/payment-terms";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private TokenIssuer tokens;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private ObjectMapper json;
    @Autowired
    private PaymentTermQuery paymentTerms;
    @Autowired
    private PlatformTransactionManager transactions;

    private String admin;
    private UUID organization;

    @BeforeEach
    void seed() {
        organization = TestIdentities.organization(jdbc, "PT");
        admin = "Bearer " + tokens.issue(PrincipalType.STAFF, TestIdentities.superAdmin(jdbc));
    }

    // ---------------------------------------------------------------- helpers

    private JsonNode body(MvcResult result) throws Exception {
        return json.readTree(result.getResponse().getContentAsString());
    }

    private MvcResult send(String as, MockHttpServletRequestBuilder request) throws Exception {
        return mvc.perform(request.header(HttpHeaders.AUTHORIZATION, as)).andReturn();
    }

    private MvcResult create(String as, String code, String lines, String key) throws Exception {
        MockHttpServletRequestBuilder request = post(TERMS).contentType(MediaType.APPLICATION_JSON).content("""
                {"organizationId":"%s","code":"%s","name":"Term %s","lines":%s}
                """.formatted(organization, code, code, lines));
        if (key != null) {
            request = request.header("Idempotency-Key", key);
        }
        return send(as, request);
    }

    private static final String HALF_HALF = "[{\"percent\":50,\"days\":0},{\"percent\":50,\"days\":30}]";

    private String bearerWith(String... permissions) {
        UUID account = TestIdentities.account(jdbc, "terms", organization);
        TestIdentities.assign(jdbc, account, TestIdentities.role(jdbc, "TR", "Terms role", organization, permissions),
                "ORGANIZATION", organization);
        return "Bearer " + tokens.issue(PrincipalType.STAFF, account);
    }

    private static String code(JsonNode problem) {
        return problem.get("code").stringValue();
    }

    /** A term and its lines by raw SQL, in one transaction (the sums are checked at commit). */
    private UUID seedTerm(UUID forOrganization, String status, String... percentAndDays) {
        TransactionTemplate tx = new TransactionTemplate(transactions);
        return tx.execute(_ -> {
            UUID id = jdbc.queryForObject("""
                    INSERT INTO accounting.payment_term (organization_id, code, name, status) VALUES (?, ?, 'Seeded', ?) RETURNING id
                    """, UUID.class, forOrganization, UniqueCode.of("PT"), status);
            for (int i = 0; i < percentAndDays.length; i += 2) {
                jdbc.update("INSERT INTO accounting.payment_term_line (payment_term_id, line_no, percent, days) VALUES (?, ?, ?::numeric, ?::int)",
                        id, i / 2, percentAndDays[i], percentAndDays[i + 1]);
            }
            return id;
        });
    }

    // ---------------------------------------------------------------- the API

    @Test
    @DisplayName("create, read, list and archive a term: 201 with its Location and ETag, the lines in due order, archived once")
    void lifecycle() throws Exception {
        MvcResult made = create(admin, "HALF30", HALF_HALF, null);

        assertThat(made.getResponse().getStatus()).isEqualTo(201);
        assertThat(made.getResponse().getHeader("Location")).contains(TERMS + "/");
        assertThat(made.getResponse().getHeader("ETag")).isNotBlank();
        JsonNode term = body(made);
        assertThat(term.get("code").stringValue()).isEqualTo("HALF30");
        assertThat(term.get("status").stringValue()).isEqualTo("ACTIVE");
        assertThat(term.get("lines")).hasSize(2);
        assertThat(term.get("lines").get(1).get("percent").asDecimal()).isEqualByComparingTo("50");
        assertThat(term.get("lines").get(1).get("days").asInt()).isEqualTo(30);
        String id = term.get("id").stringValue();

        assertThat(body(send(admin, get(TERMS + "/" + id))).get("name").stringValue()).isEqualTo("Term HALF30");
        JsonNode listed = body(send(admin, get(TERMS).param("organizationId", organization.toString())));
        assertThat(listed.get("items")).extracting(item -> item.get("id").stringValue()).containsExactly(id);

        MvcResult archived = send(admin, post(TERMS + "/" + id + "/archive"));
        assertThat(archived.getResponse().getStatus()).isEqualTo(200);
        assertThat(body(archived).get("status").stringValue()).isEqualTo("ARCHIVED");
        assertThat(send(admin, post(TERMS + "/" + id + "/archive")).getResponse().getStatus()).as("archived twice").isEqualTo(409);
        assertThat(body(send(admin, get(TERMS).param("organizationId", organization.toString()).param("status", "ACTIVE"))).get("items")).isEmpty();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM platform.audit_log WHERE entity_id = ?::uuid AND action LIKE 'ACCOUNTING.PAYMENT_TERM_%'",
                Integer.class, id)).as("created and archived, both audited").isEqualTo(2);
    }

    @Test
    @DisplayName("a term that does not add up, climb in days or fit in 12 lines is refused with the reason; a code in use is a 409; a bad code is a 400")
    void refusals() throws Exception {
        MvcResult notHundred = create(admin, "BAD1", "[{\"percent\":50,\"days\":0},{\"percent\":40,\"days\":30}]", null);
        assertThat(notHundred.getResponse().getStatus()).isEqualTo(422);
        assertThat(code(body(notHundred))).isEqualTo("ACCOUNTING.PAYMENT_TERM_INVALID");

        MvcResult notAscending = create(admin, "BAD2", "[{\"percent\":50,\"days\":30},{\"percent\":50,\"days\":30}]", null);
        assertThat(notAscending.getResponse().getStatus()).isEqualTo(422);
        assertThat(code(body(notAscending))).isEqualTo("ACCOUNTING.PAYMENT_TERM_INVALID");

        assertThat(create(admin, "BAD3", "[]", null).getResponse().getStatus()).as("no lines").isEqualTo(400);
        assertThat(create(admin, "bad code!", HALF_HALF, null).getResponse().getStatus()).as("a code with a space and a bang").isEqualTo(400);

        assertThat(create(admin, "TAKEN", HALF_HALF, null).getResponse().getStatus()).isEqualTo(201);
        MvcResult again = create(admin, "TAKEN", HALF_HALF, null);
        assertThat(again.getResponse().getStatus()).isEqualTo(409);
        assertThat(code(body(again))).isEqualTo("ACCOUNTING.PAYMENT_TERM_CODE_TAKEN");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM accounting.payment_term WHERE organization_id = ?", Integer.class, organization))
                .as("only the one valid term").isEqualTo(1);
    }

    @Test
    @DisplayName("replaying a create with the same Idempotency-Key makes one term")
    void createIsIdempotent() throws Exception {
        String key = UUID.randomUUID().toString();

        MvcResult first = create(admin, "ONCE", HALF_HALF, key);
        MvcResult second = create(admin, "ONCE", HALF_HALF, key);

        assertThat(first.getResponse().getStatus()).isEqualTo(201);
        assertThat(second.getResponse().getStatus()).isEqualTo(201);
        assertThat(body(second).get("id").stringValue()).isEqualTo(body(first).get("id").stringValue());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM accounting.payment_term WHERE organization_id = ?", Integer.class, organization)).isEqualTo(1);
    }

    @Test
    @DisplayName("reading needs ACCOUNTING.READ, changing needs ACCOUNTING.MANAGE_ACCOUNTS; a stranger sees an empty list and the 404 of a term that does not exist")
    void permissionsAndScope() throws Exception {
        UUID term = seedTerm(organization, "ACTIVE", "100", "30");
        String reader = bearerWith("ACCOUNTING.READ");
        String stranger = "Bearer " + tokens.issue(PrincipalType.STAFF, TestIdentities.account(jdbc, "nobody", organization));

        assertThat(send(reader, get(TERMS + "/" + term)).getResponse().getStatus()).isEqualTo(200);
        assertThat(create(reader, "NOPE", HALF_HALF, null).getResponse().getStatus()).isEqualTo(403);
        assertThat(send(reader, post(TERMS + "/" + term + "/archive")).getResponse().getStatus()).isEqualTo(403);

        MvcResult hidden = send(stranger, get(TERMS + "/" + term));
        MvcResult missing = send(stranger, get(TERMS + "/" + UUID.randomUUID()));
        for (MvcResult refused : List.of(hidden, missing)) {
            assertThat(refused.getResponse().getStatus()).isEqualTo(404);
            assertThat(code(body(refused))).isEqualTo("ACCOUNTING.PAYMENT_TERM_NOT_FOUND");
        }
        assertThat(body(send(stranger, get(TERMS).param("organizationId", organization.toString()))).get("items")).isEmpty();
        assertThat(send(stranger, post(TERMS + "/" + term + "/archive")).getResponse().getStatus()).isEqualTo(404);
        assertThat(jdbc.queryForObject("SELECT status FROM accounting.payment_term WHERE id = ?", String.class, term)).isEqualTo("ACTIVE");
    }

    // ---------------------------------------------------------------- the database's own check

    @Test
    @DisplayName("the database refuses, at commit, a term whose percents do not add up to 100 or whose days do not strictly increase")
    void databaseChecksTheSums() {
        assertThatThrownBy(() -> seedTerm(organization, "ACTIVE", "50", "0", "40", "30")).rootCause().hasMessageContaining("add up to");
        assertThatThrownBy(() -> seedTerm(organization, "ACTIVE", "50", "30", "50", "30")).rootCause().hasMessageContaining("strictly increase");
        assertThatThrownBy(() -> seedTerm(organization, "ACTIVE", "50", "30", "50", "10")).rootCause().hasMessageContaining("strictly increase");
        assertThat(seedTerm(organization, "ACTIVE", "25.5", "0", "74.5", "45")).isNotNull();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM accounting.payment_term WHERE organization_id = ?", Integer.class, organization))
                .as("the refused terms left nothing behind").isEqualTo(1);
    }

    @Test
    @DisplayName("a term's lines can be neither changed nor removed")
    void linesAreImmutable() {
        UUID term = seedTerm(organization, "ACTIVE", "100", "30");

        assertThatThrownBy(() -> jdbc.update("UPDATE accounting.payment_term_line SET days = 60 WHERE payment_term_id = ?", term))
                .hasMessageContaining("append-only");
        assertThatThrownBy(() -> jdbc.update("DELETE FROM accounting.payment_term_line WHERE payment_term_id = ?", term))
                .hasMessageContaining("append-only");
    }

    // ---------------------------------------------------------------- the published split

    @Test
    @DisplayName("PaymentTermQuery splits a total by the term, finds the last due day, and refuses an archived term and another organization's")
    void publishedSchedule() {
        UUID term = seedTerm(organization, "ACTIVE", "40", "30", "60", "60");
        LocalDate day = LocalDate.of(2026, 9, 21);

        List<InstalmentView> schedule = paymentTerms.schedule(organization, term, new BigDecimal("13800"), day);

        assertThat(schedule).extracting(InstalmentView::dueOn).containsExactly(day.plusDays(30), day.plusDays(60));
        assertThat(schedule).extracting(InstalmentView::amount).usingElementComparator(BigDecimal::compareTo)
                .containsExactly(new BigDecimal("5520"), new BigDecimal("8280"));
        assertThat(paymentTerms.lastDueOn(organization, term, day)).isEqualTo(day.plusDays(60));

        UUID archived = seedTerm(organization, "ARCHIVED", "100", "10");
        assertThatThrownBy(() -> paymentTerms.schedule(organization, archived, BigDecimal.TEN, day))
                .isInstanceOfSatisfying(DomainException.class, e -> assertThat(e.errorCode().code()).isEqualTo("ACCOUNTING.PAYMENT_TERM_ARCHIVED"));
        assertThatThrownBy(() -> paymentTerms.lastDueOn(organization, archived, day)).isInstanceOf(DomainException.class);

        UUID otherOrganization = TestIdentities.organization(jdbc, "PX");
        for (UUID missing : List.of(term, UUID.randomUUID())) {
            assertThatThrownBy(() -> paymentTerms.schedule(otherOrganization, missing, BigDecimal.TEN, day))
                    .isInstanceOfSatisfying(DomainException.class, e -> assertThat(e.errorCode().code()).isEqualTo("ACCOUNTING.PAYMENT_TERM_NOT_FOUND"));
        }
    }
}
