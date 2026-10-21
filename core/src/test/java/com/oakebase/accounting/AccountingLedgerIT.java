package com.oakebase.accounting;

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
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * <strong>Test 3</strong> — post the sequence a real company's first months look like (founder
 * capital across three accounts, a mid-year investor at a premium, an opening-balance entry, a
 * sale, a receipt, a depreciation-shaped entry, a dimension-tagged entry) through the real HTTP
 * posting path, then assert the trial balance is exactly zero.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@DisplayName("accounting — trial balance is exactly zero (test 3)")
class AccountingLedgerIT extends AbstractIntegrationTest {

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
    private UUID fiscalYearId;
    private final Map<String, UUID> acc = new HashMap<>();

    private static String unique(String prefix) {
        return UniqueCode.of(prefix);
    }

    @BeforeEach
    void setUp() throws Exception {
        organization = jdbc.queryForObject("""
                INSERT INTO organization.organization (code, name) VALUES (?, 'Journey Co') RETURNING id
                """, UUID.class, unique("JO"));
        bearer = "Bearer " + tokens.issue(PrincipalType.STAFF, TestIdentities.superAdmin(jdbc));

        account("bank", "1000", "Bank", "ASSET", "DEBIT", "BANK");
        account("vehicles", "1500", "Vehicles", "ASSET", "DEBIT", "FIXED_ASSETS");
        account("accumDep", "1590", "Accumulated Depreciation", "ASSET", "CREDIT", "ACCUM_DEPRECIATION");
        account("inventory", "1400", "Inventory", "ASSET", "DEBIT", "INVENTORY");
        account("ar", "1200", "AR Control", "ASSET", "DEBIT", "AR_CONTROL");
        account("ap", "2000", "AP Control", "LIABILITY", "CREDIT", "AP_CONTROL");
        account("vat", "2100", "VAT Output", "LIABILITY", "CREDIT", "VAT_OUTPUT");
        account("founderA", "3010", "Founder A — Capital", "EQUITY", "CREDIT", null);
        account("founderB", "3011", "Founder B — Capital", "EQUITY", "CREDIT", null);
        account("founderC", "3012", "Founder C — Capital", "EQUITY", "CREDIT", null);
        account("shareCapital", "3100", "Share Capital", "EQUITY", "CREDIT", "SHARE_CAPITAL");
        account("sharePremium", "3200", "Share Premium", "EQUITY", "CREDIT", "SHARE_PREMIUM");
        account("obe", "3900", "Opening Balance Equity", "EQUITY", "CREDIT", "OPENING_BALANCE_EQUITY");
        account("revenue", "4000", "Sales Revenue", "INCOME", "CREDIT", "SALES_REVENUE");
        account("deprExpense", "5100", "Depreciation Expense", "EXPENSE", "DEBIT", "DEPRECIATION_EXPENSE");

        fiscalYearId = UUID.fromString(body(perform(post("/api/v1/fiscal-years")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"organizationId":"%s","startsOn":"2026-07-01"}
                        """.formatted(organization))).andReturn())
                .get("id").stringValue());
    }

    private void account(String key, String code, String name, String type, String normal, String role) {
        acc.put(key, jdbc.queryForObject("""
                INSERT INTO accounting.account
                    (organization_id, code, name, account_type, normal_balance, role, is_postable)
                VALUES (?, ?, ?, ?, ?, ?, true) RETURNING id
                """, UUID.class, organization, code, name, type, normal, role));
    }

    private ResultActions perform(MockHttpServletRequestBuilder request) throws Exception {
        return mvc.perform(request.header(HttpHeaders.AUTHORIZATION, bearer));
    }

    private JsonNode body(MvcResult result) throws Exception {
        return json.readTree(result.getResponse().getContentAsString());
    }

    private JsonNode postJournal(String occurredAt, String sourceDocType, String lines) throws Exception {
        String type = sourceDocType == null ? "" : "\"sourceDocType\":\"" + sourceDocType + "\",";
        MvcResult result = perform(post("/api/v1/journal-entries")
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"organizationId":"%s",%s"occurredAt":"%s","memo":"m","lines":%s}
                                """.formatted(organization, type, occurredAt, lines)))
                .andReturn();
        assertThat(result.getResponse().getStatus())
                .withFailMessage("posting failed: %s", result.getResponse().getContentAsString())
                .isEqualTo(201);
        return body(result);
    }

    private String dr(String key, String amount) {
        return "{\"accountId\":\"" + acc.get(key) + "\",\"debit\":" + amount + "}";
    }

    private String cr(String key, String amount) {
        return "{\"accountId\":\"" + acc.get(key) + "\",\"credit\":" + amount + "}";
    }

    @Test
    @DisplayName("a company's first months post through the ledger and the trial balance stays zero")
    void trialBalanceIsExactlyZero() throws Exception {
        // 1 — founding capital: A 500k cash, B a 300k vehicle in kind, C 200k cash
        postJournal("2026-07-01T09:00:00Z", "MANUAL", "[" + String.join(",",
                dr("bank", "700000"), dr("vehicles", "300000"),
                cr("founderA", "500000"), cr("founderB", "300000"), cr("founderC", "200000")) + "]");

        // 2 — a new investor pays 1,000,000 for shares nominally worth 600,000
        postJournal("2026-09-15T10:00:00Z", "MANUAL", "[" + String.join(",",
                dr("bank", "1000000"), cr("shareCapital", "600000"), cr("sharePremium", "400000")) + "]");

        // 3 — opening balances of a business adopting the system mid-life. Stock is not here: inventory is a control
        // account, loaded by an opening-stock adjustment (which moves the stock ledger and the books together), never by
        // a hand-written line (core plan 43, X0). The payable names its supplier; a super admin holds CONTROL_ADJUST.
        postJournal("2026-07-01T00:00:00Z", "OPENING_BALANCE", "[" + String.join(",",
                dr("bank", "1250000"), dr("vehicles", "800000"),
                "{\"accountId\":\"" + acc.get("ap") + "\",\"credit\":300000,\"supplierId\":\""
                        + UUID.randomUUID() + "\"}",
                cr("obe", "1750000")) + "]");

        // 4 — an accountant's receivable adjustment, naming the customer: Dr AR 115 / Cr Revenue 115. (Tax accounts are
        // control accounts too: invoices post VAT, a hand-written line cannot.)
        UUID customer = UUID.randomUUID();
        postJournal("2026-09-10T10:00:00Z", null, "[" + String.join(",",
                "{\"accountId\":\"" + acc.get("ar") + "\",\"debit\":115,\"customerId\":\"" + customer + "\"}",
                cr("revenue", "115")) + "]");

        // 5 — the customer pays: Dr Bank 115 / Cr AR 115
        postJournal("2026-09-10T12:00:00Z", null, "[" + String.join(",",
                dr("bank", "115"),
                "{\"accountId\":\"" + acc.get("ar") + "\",\"credit\":115,\"customerId\":\"" + customer + "\"}") + "]");

        // 6 — a depreciation-shaped entry
        postJournal("2026-09-30T00:00:00Z", "MANUAL", "[" + String.join(",",
                dr("deprExpense", "5000"), cr("accumDep", "5000")) + "]");

        // 7 — an entry carrying an analysis dimension on a line
        JsonNode dimEntry = postJournal("2026-09-15T00:00:00Z", "MANUAL", "[" + String.join(",",
                "{\"accountId\":\"" + acc.get("bank") + "\",\"debit\":10,\"dimensions\":{\"fund\":\"grant-2026\"}}",
                cr("revenue", "10")) + "]");

        // --- the trial balance is exactly zero ---
        JsonNode rows = body(perform(get("/api/v1/ledger/trial-balance")
                .param("organizationId", organization.toString())
                .param("fiscalYearId", fiscalYearId.toString())).andReturn());

        BigDecimal netSum = BigDecimal.ZERO;
        BigDecimal debitSum = BigDecimal.ZERO;
        BigDecimal creditSum = BigDecimal.ZERO;
        BigDecimal founderANet = null;
        for (JsonNode row : rows) {
            netSum = netSum.add(row.get("net").asDecimal());
            debitSum = debitSum.add(row.get("debitTotal").asDecimal());
            creditSum = creditSum.add(row.get("creditTotal").asDecimal());
            if ("3010".equals(row.get("accountCode").stringValue())) {
                founderANet = row.get("net").asDecimal();
            }
        }
        assertThat(netSum).isEqualByComparingTo("0");
        assertThat(debitSum).isEqualByComparingTo(creditSum);
        assertThat(founderANet).isEqualByComparingTo("-500000");   // credit-normal: 0 dr − 500000 cr

        // bank: every touch was a debit — 700000 + 1000000 + 1250000 + 115 + 10
        JsonNode bankBalance = body(perform(get("/api/v1/ledger/accounts/" + acc.get("bank") + "/balance"))
                .andReturn());
        assertThat(bankBalance.get("balance").asDecimal()).isEqualByComparingTo("2950125");

        // the dimension round-trips through the jsonb column
        JsonNode fetched = body(perform(get("/api/v1/journal-entries/" + dimEntry.get("id").stringValue()))
                .andReturn());
        assertThat(fetched.get("lines").get(0).get("dimensions").get("fund").stringValue())
                .isEqualTo("grant-2026");
    }
}
