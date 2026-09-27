package com.oakebase.accounting;

import com.oakebase.platform.api.security.PrincipalType;
import com.oakebase.platform.api.security.TokenIssuer;
import com.oakebase.support.AbstractIntegrationTest;
import com.oakebase.support.TestIdentities;
import com.oakebase.support.UniqueCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/** HTTP vertical slice for the chart of accounts. Conventions as in {@code OrganizationApiIT}. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@DisplayName("accounting API — chart of accounts")
class AccountingApiIT extends AbstractIntegrationTest {

    private static final String ACCOUNTS = "/api/v1/accounts";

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

    private static String unique(String prefix) {
        return UniqueCode.of(prefix);
    }

    @BeforeEach
    void setUp() {
        organization = jdbc.queryForObject("""
                INSERT INTO organization.organization (code, name) VALUES (?, 'Books Co') RETURNING id
                """, UUID.class, unique("BO"));
        bearer = "Bearer " + tokens.issue(PrincipalType.STAFF, TestIdentities.superAdmin(jdbc));
    }

    private ResultActions perform(MockHttpServletRequestBuilder request) throws Exception {
        return mvc.perform(request.header(HttpHeaders.AUTHORIZATION, bearer));
    }

    private JsonNode body(MvcResult result) throws Exception {
        return json.readTree(result.getResponse().getContentAsString());
    }

    private JsonNode createAccount(String bodyJson) throws Exception {
        MvcResult result = perform(post(ACCOUNTS)
                        .contentType(MediaType.APPLICATION_JSON).content(bodyJson))
                .andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(201);
        return body(result);
    }

    @Test
    @DisplayName("create a heading, a leaf under it, list, get, update")
    void createListGetUpdate() throws Exception {
        JsonNode assets = createAccount("""
                {"organizationId":"%s","code":"1000","name":"Assets","accountType":"ASSET",
                 "postable":false}
                """.formatted(organization));
        assertThat(assets.get("normalBalance").stringValue()).isEqualTo("DEBIT");
        assertThat(assets.get("postable").booleanValue()).isFalse();

        JsonNode bank = createAccount("""
                {"organizationId":"%s","code":"1100","name":"Bank","accountType":"ASSET",
                 "parentId":"%s","role":"BANK"}
                """.formatted(organization, assets.get("id").stringValue()));
        assertThat(bank.get("role").stringValue()).isEqualTo("BANK");
        assertThat(bank.get("postable").booleanValue()).isTrue();

        String list = perform(get(ACCOUNTS).param("organizationId", organization.toString()))
                .andReturn().getResponse().getContentAsString();
        assertThat(json.readTree(list)).hasSize(2);

        String etag = perform(get(ACCOUNTS + "/" + bank.get("id").stringValue()))
                .andReturn().getResponse().getHeader("ETag");

        MvcResult updated = perform(put(ACCOUNTS + "/" + bank.get("id").stringValue())
                        .header(HttpHeaders.IF_MATCH, etag)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"Bank — main current account","parentId":"%s",
                                 "postable":true,"role":"BANK"}
                                """.formatted(assets.get("id").stringValue())))
                .andReturn();
        assertThat(updated.getResponse().getStatus()).isEqualTo(200);
        assertThat(body(updated).get("name").stringValue()).isEqualTo("Bank — main current account");
    }

    @Test
    @DisplayName("a contra account: Accumulated Depreciation is an ASSET carrying a CREDIT balance")
    void contraAccount() throws Exception {
        JsonNode accumDep = createAccount("""
                {"organizationId":"%s","code":"1590","name":"Accumulated Depreciation",
                 "accountType":"ASSET","normalBalance":"CREDIT","role":"ACCUM_DEPRECIATION"}
                """.formatted(organization));
        assertThat(accumDep.get("accountType").stringValue()).isEqualTo("ASSET");
        assertThat(accumDep.get("normalBalance").stringValue()).isEqualTo("CREDIT");
    }

    @Nested
    @DisplayName("rejections")
    class Rejections {

        @Test
        @DisplayName("a duplicate code in one organization is 409")
        void duplicateCode() throws Exception {
            createAccount("""
                    {"organizationId":"%s","code":"4100","name":"Sales","accountType":"INCOME"}
                    """.formatted(organization));
            MvcResult result = perform(post(ACCOUNTS)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"organizationId":"%s","code":"4100","name":"Other Sales",
                                     "accountType":"INCOME"}
                                    """.formatted(organization)))
                    .andReturn();
            assertThat(result.getResponse().getStatus()).isEqualTo(409);
            assertThat(body(result).get("code").stringValue()).isEqualTo("ACCOUNTING.ACCOUNT_CODE_TAKEN");
        }

        @Test
        @DisplayName("a role already mapped to another account is 409")
        void duplicateRole() throws Exception {
            createAccount("""
                    {"organizationId":"%s","code":"1200","name":"AR","accountType":"ASSET",
                     "role":"AR_CONTROL"}
                    """.formatted(organization));
            MvcResult result = perform(post(ACCOUNTS)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"organizationId":"%s","code":"1201","name":"AR 2",
                                     "accountType":"ASSET","role":"AR_CONTROL"}
                                    """.formatted(organization)))
                    .andReturn();
            assertThat(result.getResponse().getStatus()).isEqualTo(409);
            assertThat(body(result).get("code").stringValue()).isEqualTo("ACCOUNTING.ACCOUNT_ROLE_TAKEN");
        }

        @Test
        @DisplayName("a parent in another organization is 409")
        void parentInAnotherOrg() throws Exception {
            UUID otherOrg = jdbc.queryForObject("""
                    INSERT INTO organization.organization (code, name) VALUES (?, 'Other') RETURNING id
                    """, UUID.class, unique("OO"));
            UUID foreignParent = jdbc.queryForObject("""
                    INSERT INTO accounting.account (organization_id, code, name, account_type, normal_balance, is_postable)
                    VALUES (?, '1000', 'Assets', 'ASSET', 'DEBIT', false) RETURNING id
                    """, UUID.class, otherOrg);

            MvcResult result = perform(post(ACCOUNTS)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"organizationId":"%s","code":"1100","name":"Bank",
                                     "accountType":"ASSET","parentId":"%s"}
                                    """.formatted(organization, foreignParent)))
                    .andReturn();
            assertThat(result.getResponse().getStatus()).isEqualTo(409);
            assertThat(body(result).get("code").stringValue()).isEqualTo("ACCOUNTING.ACCOUNT_PARENT_INVALID");
        }

        @Test
        @DisplayName("re-parenting an account under its own descendant is refused")
        void reparentCycle() throws Exception {
            JsonNode a = createAccount("""
                    {"organizationId":"%s","code":"1000","name":"A","accountType":"ASSET","postable":false}
                    """.formatted(organization));
            JsonNode b = createAccount("""
                    {"organizationId":"%s","code":"1100","name":"B","accountType":"ASSET",
                     "parentId":"%s","postable":false}
                    """.formatted(organization, a.get("id").stringValue()));

            String etagA = perform(get(ACCOUNTS + "/" + a.get("id").stringValue()))
                    .andReturn().getResponse().getHeader("ETag");
            MvcResult result = perform(put(ACCOUNTS + "/" + a.get("id").stringValue())
                            .header(HttpHeaders.IF_MATCH, etagA)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"name":"A","parentId":"%s","postable":false}
                                    """.formatted(b.get("id").stringValue())))
                    .andReturn();
            assertThat(result.getResponse().getStatus()).isEqualTo(409);
            assertThat(body(result).get("code").stringValue()).isEqualTo("ACCOUNTING.ACCOUNT_PARENT_INVALID");
        }

        @Test
        @DisplayName("a missing account type is 400")
        void missingType() throws Exception {
            MvcResult result = perform(post(ACCOUNTS)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"organizationId":"%s","code":"1000","name":"Bank"}
                                    """.formatted(organization)))
                    .andReturn();
            assertThat(result.getResponse().getStatus()).isEqualTo(400);
        }

        @Test
        @DisplayName("an unknown role string is 400")
        void unknownRole() throws Exception {
            MvcResult result = perform(post(ACCOUNTS)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"organizationId":"%s","code":"1000","name":"Bank",
                                     "accountType":"ASSET","role":"NONSENSE"}
                                    """.formatted(organization)))
                    .andReturn();
            assertThat(result.getResponse().getStatus()).isEqualTo(400);
        }
    }

    @Test
    @DisplayName("archive then activate")
    void archiveActivate() throws Exception {
        JsonNode a = createAccount("""
                {"organizationId":"%s","code":"5400","name":"Rent","accountType":"EXPENSE"}
                """.formatted(organization));
        String id = a.get("id").stringValue();

        MvcResult archived = perform(post(ACCOUNTS + "/" + id + "/archive")).andReturn();
        assertThat(body(archived).get("status").stringValue()).isEqualTo("ARCHIVED");
        MvcResult activated = perform(post(ACCOUNTS + "/" + id + "/activate")).andReturn();
        assertThat(body(activated).get("status").stringValue()).isEqualTo("ACTIVE");
    }

    @Test
    @DisplayName("?status= filters the account list")
    void listFiltersByStatus() throws Exception {
        JsonNode active = createAccount("""
                {"organizationId":"%s","code":"6000","name":"Active Acc","accountType":"EXPENSE"}
                """.formatted(organization));
        JsonNode toArchive = createAccount("""
                {"organizationId":"%s","code":"6001","name":"Will Archive","accountType":"EXPENSE"}
                """.formatted(organization));
        perform(post(ACCOUNTS + "/" + toArchive.get("id").stringValue() + "/archive")).andReturn();

        String activeOnly = perform(get(ACCOUNTS)
                        .param("organizationId", organization.toString())
                        .param("status", "ACTIVE"))
                .andReturn().getResponse().getContentAsString();
        assertThat(json.readTree(activeOnly).get("items")).hasSize(1);
        assertThat(json.readTree(activeOnly).get("items").get(0).get("id").stringValue())
                .isEqualTo(active.get("id").stringValue());

        String archivedOnly = perform(get(ACCOUNTS)
                        .param("organizationId", organization.toString())
                        .param("status", "ARCHIVED"))
                .andReturn().getResponse().getContentAsString();
        assertThat(json.readTree(archivedOnly).get("items")).hasSize(1);
        assertThat(json.readTree(archivedOnly).get("items").get(0).get("id").stringValue())
                .isEqualTo(toArchive.get("id").stringValue());

        String all = perform(get(ACCOUNTS).param("organizationId", organization.toString()))
                .andReturn().getResponse().getContentAsString();
        assertThat(json.readTree(all).get("items")).hasSize(2);
    }

    @Test
    @DisplayName("archiving an account that has journal lines posted against it is 409 ACCOUNT_IN_USE")
    void archiveInUseIs409() throws Exception {
        JsonNode account = createAccount("""
                {"organizationId":"%s","code":"1000","name":"Bank","accountType":"ASSET"}
                """.formatted(organization));
        UUID accountId = UUID.fromString(account.get("id").stringValue());

        UUID fiscalYear = jdbc.queryForObject("""
                INSERT INTO accounting.fiscal_year (organization_id, label, starts_on, ends_on)
                VALUES (?, '2026-2027', DATE '2026-07-01', DATE '2027-06-30') RETURNING id
                """, UUID.class, organization);
        UUID period = jdbc.queryForObject("""
                INSERT INTO accounting.fiscal_period (fiscal_year_id, period_no, starts_on, ends_on)
                VALUES (?, 1, DATE '2026-07-01', DATE '2027-06-30') RETURNING id
                """, UUID.class, fiscalYear);
        UUID otherAccount = jdbc.queryForObject("""
                INSERT INTO accounting.account
                    (organization_id, code, name, account_type, normal_balance, is_postable)
                VALUES (?, '4000', 'Sales', 'INCOME', 'CREDIT', true) RETURNING id
                """, UUID.class, organization);
        jdbc.update("""
                WITH e AS (
                    INSERT INTO accounting.journal_entry
                        (entry_no, organization_id, fiscal_period_id, occurred_at, source_doc_type)
                    VALUES ('X-IN-USE', ?, ?, now(), 'MANUAL') RETURNING id
                )
                INSERT INTO accounting.journal_line (journal_entry_id, line_no, account_id, debit, credit)
                SELECT e.id, x.line_no, x.account_id, x.debit, x.credit
                FROM e, (VALUES (1, ?::uuid, 100::numeric, 0::numeric), (2, ?::uuid, 0::numeric, 100::numeric))
                         AS x(line_no, account_id, debit, credit)
                """, organization, period, accountId, otherAccount);

        MvcResult result = perform(post(ACCOUNTS + "/" + accountId + "/archive")).andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(409);
        assertThat(body(result).get("code").stringValue()).isEqualTo("ACCOUNTING.ACCOUNT_IN_USE");
    }
}
