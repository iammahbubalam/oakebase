package com.oakebase.accounting;

import com.jayway.jsonpath.JsonPath;
import com.oakebase.accounting.internal.permission.AccountingPermission;
import com.oakebase.platform.api.security.PrincipalType;
import com.oakebase.platform.api.security.TokenIssuer;
import com.oakebase.support.AbstractIntegrationTest;
import com.oakebase.support.TestIdentities;
import com.oakebase.support.UniqueCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Test 6 for {@code accounting}: an {@code ORGANIZATION}-scoped caller for org A cannot read or
 * manage org B's accounts, fiscal years or periods by direct id. Out-of-scope is 404, the same
 * code as a nonexistent id.
 */
@DisplayName("accounting isolation")
@AutoConfigureMockMvc
class AccountingIsolationIT extends AbstractIntegrationTest {

    @Autowired
    private MockMvc mvc;
    @Autowired
    private TokenIssuer tokens;
    @Autowired
    private JdbcTemplate jdbc;

    private UUID orgA;
    private UUID orgB;
    private UUID accountInB;
    private UUID yearInB;
    private UUID periodInB;
    private UUID entryInB;
    private String staffInA;

    private static String unique(String prefix) {
        return UniqueCode.of(prefix);
    }

    @BeforeEach
    void setUp() {
        orgA = jdbc.queryForObject("""
                INSERT INTO organization.organization (code, name) VALUES (?, 'A Co') RETURNING id
                """, UUID.class, unique("A"));
        orgB = jdbc.queryForObject("""
                INSERT INTO organization.organization (code, name) VALUES (?, 'B Co') RETURNING id
                """, UUID.class, unique("B"));
        accountInB = jdbc.queryForObject("""
                INSERT INTO accounting.account (organization_id, code, name, account_type, normal_balance)
                VALUES (?, '1100', 'Bank', 'ASSET', 'DEBIT') RETURNING id
                """, UUID.class, orgB);
        yearInB = jdbc.queryForObject("""
                INSERT INTO accounting.fiscal_year (organization_id, label, starts_on, ends_on)
                VALUES (?, '2026-2027', DATE '2026-07-01', DATE '2027-06-30') RETURNING id
                """, UUID.class, orgB);
        periodInB = jdbc.queryForObject("""
                INSERT INTO accounting.fiscal_period (fiscal_year_id, period_no, starts_on, ends_on)
                VALUES (?, 1, DATE '2026-07-01', DATE '2026-07-31') RETURNING id
                """, UUID.class, yearInB);
        entryInB = jdbc.queryForObject("""
                WITH e AS (
                    INSERT INTO accounting.journal_entry
                        (entry_no, organization_id, fiscal_period_id, occurred_at, source_doc_type)
                    VALUES ('JE-B-1', ?, ?, now(), 'MANUAL') RETURNING id
                ), l AS (
                    INSERT INTO accounting.journal_line (journal_entry_id, line_no, account_id, debit, credit)
                    SELECT e.id, v.line_no, ?::uuid, v.debit, v.credit
                    FROM e, (VALUES (1, 100::numeric, 0::numeric), (2, 0::numeric, 100::numeric))
                             AS v(line_no, debit, credit)
                    RETURNING journal_entry_id
                )
                SELECT id FROM e
                """, UUID.class, orgB, periodInB, accountInB);

        UUID account = TestIdentities.account(jdbc, "staff", orgA);
        UUID role = TestIdentities.role(jdbc, "ACC", "Accountant", orgA,
                AccountingPermission.READ.code(), AccountingPermission.MANAGE_ACCOUNTS.code(),
                AccountingPermission.POST.code());
        TestIdentities.assign(jdbc, account, role, "ORGANIZATION", orgA);
        staffInA = "Bearer " + tokens.issue(PrincipalType.STAFF, account);
    }

    private ResultActions asStaff(MockHttpServletRequestBuilder request) throws Exception {
        return mvc.perform(request.header(HttpHeaders.AUTHORIZATION, staffInA));
    }

    @Test
    @DisplayName("can create and list accounts in their own organization")
    void ownOrgWorks() throws Exception {
        asStaff(post("/api/v1/accounts")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"organizationId":"%s","code":"1000","name":"Assets","accountType":"ASSET"}
                        """.formatted(orgA)))
                .andExpect(status().isCreated());
        asStaff(get("/api/v1/accounts").param("organizationId", orgA.toString()))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("reading another organization's account by direct id is 404, not 403")
    void cannotReadForeignAccount() throws Exception {
        asStaff(get("/api/v1/accounts/" + accountInB)).andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("archiving another organization's account by direct id is 404, not 403")
    void cannotArchiveForeignAccount() throws Exception {
        asStaff(post("/api/v1/accounts/" + accountInB + "/archive")).andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("out-of-scope and nonexistent accounts return the identical error code, not just the same status")
    void outOfScopeIndistinguishableFromAbsent() throws Exception {
        String foreign = asStaff(get("/api/v1/accounts/" + accountInB))
                .andExpect(status().isNotFound())
                .andReturn().getResponse().getContentAsString();
        String absent = asStaff(get("/api/v1/accounts/" + UUID.randomUUID()))
                .andExpect(status().isNotFound())
                .andReturn().getResponse().getContentAsString();
        assertThat(JsonPath.<String>read(foreign, "$.code"))
                .isEqualTo(JsonPath.read(absent, "$.code"));
    }

    @Test
    @DisplayName("listing another organization returns an empty list, not a 403")
    void listForeignOrgIsEmpty() throws Exception {
        String body = asStaff(get("/api/v1/accounts").param("organizationId", orgB.toString()))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(JsonPath.<java.util.List<?>>read(body, "$.items")).isEmpty();
    }

    @Test
    @DisplayName("closing another organization's fiscal period by direct id is 404, not 403")
    void cannotCloseForeignPeriod() throws Exception {
        String foreign = asStaff(post("/api/v1/fiscal-periods/" + periodInB + "/close"))
                .andExpect(status().isNotFound())
                .andReturn().getResponse().getContentAsString();
        String absent = asStaff(post("/api/v1/fiscal-periods/" + UUID.randomUUID() + "/close"))
                .andExpect(status().isNotFound())
                .andReturn().getResponse().getContentAsString();
        assertThat(JsonPath.<String>read(foreign, "$.code"))
                .isEqualTo(JsonPath.read(absent, "$.code"));
    }

    @Test
    @DisplayName("reading another organization's fiscal year by direct id is 404, not 403")
    void cannotReadForeignYear() throws Exception {
        asStaff(get("/api/v1/fiscal-years/" + yearInB)).andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("listing another organization's fiscal years returns an empty list, not a 403")
    void listForeignOrgYearsIsEmpty() throws Exception {
        String body = asStaff(get("/api/v1/fiscal-years").param("organizationId", orgB.toString()))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(JsonPath.<java.util.List<?>>read(body, "$")).isEmpty();
    }

    @Test
    @DisplayName("reading another organization's journal entry by direct id is 404, not 403")
    void cannotReadForeignEntry() throws Exception {
        asStaff(get("/api/v1/journal-entries/" + entryInB)).andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("reversing another organization's journal entry by direct id is 404, not 403")
    void cannotReverseForeignEntry() throws Exception {
        String foreign = asStaff(post("/api/v1/journal-entries/" + entryInB + "/reverse")
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"occurredAt\":\"2026-07-15T00:00:00Z\"}"))
                .andExpect(status().isNotFound())
                .andReturn().getResponse().getContentAsString();
        String absent = asStaff(post("/api/v1/journal-entries/" + UUID.randomUUID() + "/reverse")
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"occurredAt\":\"2026-07-15T00:00:00Z\"}"))
                .andExpect(status().isNotFound())
                .andReturn().getResponse().getContentAsString();
        assertThat(JsonPath.<String>read(foreign, "$.code"))
                .isEqualTo(JsonPath.read(absent, "$.code"));
    }

    @Test
    @DisplayName("an unauthenticated caller gets 401")
    void unauthenticated() throws Exception {
        mvc.perform(get("/api/v1/accounts/" + accountInB)).andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("/ledger/accounts/{id}/balance for a foreign account is 404, the same code as a nonexistent id")
    void ledgerAccountBalanceIsolated() throws Exception {
        String foreign = asStaff(get("/api/v1/ledger/accounts/" + accountInB + "/balance"))
                .andExpect(status().isNotFound())
                .andReturn().getResponse().getContentAsString();
        String absent = asStaff(get("/api/v1/ledger/accounts/" + UUID.randomUUID() + "/balance"))
                .andExpect(status().isNotFound())
                .andReturn().getResponse().getContentAsString();
        assertThat(JsonPath.<String>read(foreign, "$.code")).isEqualTo(JsonPath.read(absent, "$.code"));
    }

    @Test
    @DisplayName("/ledger/trial-balance for a foreign organization is 403, not a leaked empty result")
    void ledgerTrialBalanceIsolated() throws Exception {
        asStaff(get("/api/v1/ledger/trial-balance")
                .param("organizationId", orgB.toString())
                .param("fiscalYearId", yearInB.toString()))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("/ledger/entries for a foreign organization is 403")
    void ledgerEntriesIsolated() throws Exception {
        asStaff(get("/api/v1/ledger/entries")
                .param("organizationId", orgB.toString())
                .param("sourceDocType", "MANUAL")
                .param("sourceDocId", UUID.randomUUID().toString()))
                .andExpect(status().isForbidden());
    }
}
