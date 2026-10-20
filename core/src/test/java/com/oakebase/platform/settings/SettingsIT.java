package com.oakebase.platform.settings;

import com.oakebase.organization.internal.settings.OrganizationSettings;
import com.oakebase.platform.api.security.PrincipalType;
import com.oakebase.platform.api.security.ScopeRef;
import com.oakebase.platform.api.security.ScopeType;
import com.oakebase.platform.api.security.TokenIssuer;
import com.oakebase.platform.api.settings.Settings;
import com.oakebase.support.AbstractIntegrationTest;
import com.oakebase.support.TestIdentities;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.IntFunction;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The settings engine end to end (core plan 42): per-organization values, inheritance down the place hierarchy,
 * permission AND scope, optimistic locking, audit - against a real PostgreSQL, with fixtures built by raw SQL so a bug
 * in the code under test cannot agree with itself.
 *
 * <p>The heart of it is {@link #twoOrganizationsHoldIndependentValues}: the same key, two organizations, no leakage in
 * either direction - and {@link #everyRefusalLooksTheSame}, which proves nothing about another organization can be
 * learnt from the way a request is refused (rule 16).
 *
 * <p>Written in two rounds: the second answered the independent audit of the slice, which found that the first round's
 * mutation checks passed while several real behaviours were untested (each such test says so).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@DisplayName("business settings, per organization")
class SettingsIT extends AbstractIntegrationTest {

    private static final String WEEK = "organization.week.starts_on";
    private static final String NEAR_EXPIRY = TestSettings.ANYWHERE.key();
    private static final String LOOSENED = TestSettings.ABOVE_THE_PLACE.key();
    private static final String NOT_FOUND = "COMMON.SETTING_NOT_FOUND";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private TokenIssuer tokens;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private ObjectMapper json;
    @Autowired
    private Settings settings;

    private UUID orgA;
    private UUID orgUnitA;
    private UUID shopA1;
    private UUID shopA2;
    private UUID orgB;

    private String adminA;
    private String adminB;
    private String readerA;
    private String nobodyA;
    private String branchManagerA1;

    @BeforeEach
    void seed() {
        orgA = TestIdentities.organization(jdbc, "SETA");
        orgUnitA = TestIdentities.orgUnit(jdbc, orgA, "OU", null);
        shopA1 = TestIdentities.location(jdbc, orgA, "S1", null, orgUnitA, "STORE");
        shopA2 = TestIdentities.location(jdbc, orgA, "S2", null, orgUnitA, "STORE");
        orgB = TestIdentities.organization(jdbc, "SETB");

        adminA = bearerFor(orgA, "ORGANIZATION", orgA, "ORGANIZATION.READ", "ORGANIZATION.MANAGE", "TESTING.ALPHA", "TESTING.BETA");
        adminB = bearerFor(orgB, "ORGANIZATION", orgB, "ORGANIZATION.READ", "ORGANIZATION.MANAGE", "TESTING.ALPHA", "TESTING.BETA");
        readerA = bearerFor(orgA, "ORGANIZATION", orgA, "ORGANIZATION.READ", "TESTING.ALPHA");
        nobodyA = "Bearer " + tokens.issue(PrincipalType.STAFF, TestIdentities.account(jdbc, "nobody", orgA));
        branchManagerA1 = bearerFor(orgA, "LOCATION", shopA1, "TESTING.ALPHA", "TESTING.BETA");
    }

    // ---------------------------------------------------------------- the basics

    @Test
    @DisplayName("before anyone configures anything every setting reads its default, from the default, at version 0")
    void defaultsBeforeAnyoneConfiguresAnything() throws Exception {
        JsonNode list = list(adminA, orgA, null);

        JsonNode week = byKey(list, WEEK);
        assertThat(week.get("value").stringValue()).isEqualTo("SATURDAY");
        assertThat(week.get("source").get("kind").stringValue()).isEqualTo("DEFAULT");
        assertThat(longOf(week, "version")).isZero();
        assertThat(boolOf(week, "manageable")).isTrue();
        assertThat(byKey(list, "organization.week.weekend_days").get("value").toString()).isEqualTo("[\"FRIDAY\"]");
        assertThat(byKey(list, "organization.business_day.starts_at").get("value").stringValue()).isEqualTo("00:00");
        assertThat(settings.get(OrganizationSettings.WEEK_STARTS_ON, ScopeRef.organization(orgA))).isEqualTo("SATURDAY");
    }

    @Test
    @DisplayName("a value saved at the organization is stored with its organization, and read back with the version the database holds")
    void settingAtOrganizationIsStoredVersionedAndRead() throws Exception {
        MvcResult saved = put(adminA, orgA, WEEK, "ORGANIZATION", orgA, "SUNDAY", "\"0\"");

        assertThat(saved.getResponse().getStatus()).as(body(saved)).isEqualTo(200);
        String version = etag(saved);
        assertThat(version).isEqualTo(current(orgA, WEEK, orgA)).isNotEqualTo("\"0\"");
        assertThat(node(saved).get("value").stringValue()).isEqualTo("SUNDAY");
        assertThat(node(saved).get("source").get("kind").stringValue()).isEqualTo("ORGANIZATION");
        assertThat(jdbc.queryForObject("SELECT organization_id FROM platform.setting_value WHERE setting_key = ? AND scope_id = ?",
                UUID.class, WEEK, orgA)).as("the row names its organization").isEqualTo(orgA);
        assertThat(settings.get(OrganizationSettings.WEEK_STARTS_ON, ScopeRef.organization(orgA))).isEqualTo("SUNDAY");
        assertThat("\"" + longOf(byKey(list(adminA, orgA, null), WEEK), "version") + "\"").isEqualTo(version);
    }

    @Test
    @DisplayName("a change must quote the version it was built from: stale is 412, missing is 428, current wins and moves the version on")
    void changesAreVersioned() throws Exception {
        String first = etag(put(adminA, orgA, WEEK, "ORGANIZATION", orgA, "SUNDAY", "\"0\""));

        MvcResult stale = put(adminA, orgA, WEEK, "ORGANIZATION", orgA, "MONDAY", "\"0\"");
        MvcResult missing = put(adminA, orgA, WEEK, "ORGANIZATION", orgA, "MONDAY", null);
        MvcResult currentQuote = put(adminA, orgA, WEEK, "ORGANIZATION", orgA, "MONDAY", first);

        assertThat(stale.getResponse().getStatus()).isEqualTo(412);
        assertThat(code(stale)).isEqualTo("COMMON.VERSION_CONFLICT");
        assertThat(missing.getResponse().getStatus()).isEqualTo(428);
        assertThat(currentQuote.getResponse().getStatus()).isEqualTo(200);
        assertThat(etag(currentQuote)).isNotEqualTo(first);
        assertThat(settings.get(OrganizationSettings.WEEK_STARTS_ON, ScopeRef.organization(orgA))).isEqualTo("MONDAY");
    }

    @Test
    @DisplayName("quoting a version for a value that does not exist yet is refused - the first save must say version 0")
    void firstSaveMustQuoteVersionZero() throws Exception {
        MvcResult quotesTheFuture = put(adminA, orgA, WEEK, "ORGANIZATION", orgA, "SUNDAY", "\"3\"");
        MvcResult revertsWhatIsNotThere = delete(adminA, orgA, WEEK, "ORGANIZATION", orgA, "\"3\"");

        assertThat(quotesTheFuture.getResponse().getStatus()).isEqualTo(412);
        assertThat(code(quotesTheFuture)).isEqualTo("COMMON.VERSION_CONFLICT");
        assertThat(revertsWhatIsNotThere.getResponse().getStatus()).isEqualTo(412);
        assertThat(count("WHERE organization_id = ?", orgA)).isZero();
    }

    @Test
    @DisplayName("a quote taken before a revert cannot overwrite the value saved after it (audit finding: the version used to restart at 1)")
    void staleQuoteAfterRevertAndResaveIsRefused() throws Exception {
        String seenByAdmin2 = etag(put(adminA, orgA, WEEK, "ORGANIZATION", orgA, "SUNDAY", "\"0\""));

        assertThat(delete(adminA, orgA, WEEK, "ORGANIZATION", orgA, seenByAdmin2).getResponse().getStatus()).isEqualTo(204);
        String resaved = etag(put(adminA, orgA, WEEK, "ORGANIZATION", orgA, "MONDAY", "\"0\""));
        MvcResult lateOverwrite = put(adminA, orgA, WEEK, "ORGANIZATION", orgA, "TUESDAY", seenByAdmin2);

        assertThat(resaved).as("a version is never reused").isNotEqualTo(seenByAdmin2);
        assertThat(lateOverwrite.getResponse().getStatus()).isEqualTo(412);
        assertThat(settings.get(OrganizationSettings.WEEK_STARTS_ON, ScopeRef.organization(orgA))).isEqualTo("MONDAY");
    }

    @Test
    @DisplayName("saving the value that is already stored changes nothing: same version, no audit row (audit finding)")
    void savingTheSameValueIsANoOp() throws Exception {
        String first = etag(put(adminA, orgA, WEEK, "ORGANIZATION", orgA, "SUNDAY", "\"0\""));
        int auditBefore = auditCount(orgA, WEEK);

        MvcResult again = put(adminA, orgA, WEEK, "ORGANIZATION", orgA, "SUNDAY", first);

        assertThat(again.getResponse().getStatus()).isEqualTo(200);
        assertThat(etag(again)).isEqualTo(first);
        assertThat(auditCount(orgA, WEEK)).isEqualTo(auditBefore);
    }

    @Test
    @DisplayName("a value that breaks the setting's rule is refused with the rule, and nothing is stored")
    void invalidValuesAreRefused() throws Exception {
        MvcResult notADay = put(adminA, orgA, WEEK, "ORGANIZATION", orgA, "FUNDAY", "\"0\"");
        MvcResult tooMany = putRaw(adminA, orgA, "organization.week.weekend_days", "ORGANIZATION", orgA,
                List.of("FRIDAY", "SATURDAY", "SUNDAY", "MONDAY"), "\"0\"");
        MvcResult badTime = put(adminA, orgA, "organization.business_day.starts_at", "ORGANIZATION", orgA, "25:00", "\"0\"");
        MvcResult wrongType = putRaw(adminA, orgA, WEEK, "ORGANIZATION", orgA, 7, "\"0\"");
        MvcResult tooLarge = putRawJson(adminA, orgA, NEAR_EXPIRY, "ORGANIZATION", orgA, "1e400", "\"0\"");
        MvcResult control = putRaw(adminA, orgA, WEEK, "ORGANIZATION", orgA, "SUN\u0000DAY", "\"0\"");

        for (MvcResult result : List.of(notADay, tooMany, badTime, wrongType, tooLarge, control)) {
            assertThat(result.getResponse().getStatus()).as(body(result)).isEqualTo(400);
            assertThat(code(result)).isEqualTo("COMMON.SETTING_VALUE_INVALID");
        }
        assertThat(node(notADay).get("message").stringValue()).contains("one of");
        assertThat(count("WHERE organization_id = ?", orgA)).isZero();
    }

    @Test
    @DisplayName("a setting can only be set at the kinds of place its definition allows - and the list does not offer it elsewhere (audit finding)")
    void scopeKindIsLimitedByTheDefinition() throws Exception {
        MvcResult atLocation = put(adminA, orgA, WEEK, "LOCATION", shopA1, "SUNDAY", "\"0\"");
        JsonNode atShop = list(adminA, orgA, new ScopeRef(ScopeType.LOCATION, shopA1));

        assertThat(atLocation.getResponse().getStatus()).as(body(atLocation)).isEqualTo(422);
        assertThat(code(atLocation)).isEqualTo("COMMON.SETTING_SCOPE_NOT_ALLOWED");
        assertThat(count("WHERE organization_id = ?", orgA)).isZero();
        assertThat(boolOf(byKey(atShop, WEEK), "manageable")).isFalse();
        assertThat(boolOf(byKey(atShop, NEAR_EXPIRY), "manageable")).isTrue();
    }

    @Test
    @DisplayName("values are normalised before they are stored (times HH:mm)")
    void valuesAreNormalised() throws Exception {
        put(adminA, orgA, "organization.business_day.starts_at", "ORGANIZATION", orgA, "04:05", "\"0\"");

        assertThat(jdbc.queryForObject("SELECT value::text FROM platform.setting_value WHERE setting_key = ? AND organization_id = ?",
                String.class, "organization.business_day.starts_at", orgA)).isEqualTo("\"04:05\"");
        assertThat(settings.get(OrganizationSettings.BUSINESS_DAY_STARTS_AT, ScopeRef.organization(orgA)))
                .isEqualTo(LocalTime.of(4, 5));
    }

    // ---------------------------------------------------------------- different organizations, different settings

    @Test
    @DisplayName("two organizations hold independent values of the same key - neither sees nor changes the other's")
    void twoOrganizationsHoldIndependentValues() throws Exception {
        put(adminA, orgA, WEEK, "ORGANIZATION", orgA, "SUNDAY", "\"0\"");

        // B has not configured anything: it reads the default, not A's value.
        assertThat(byKey(list(adminB, orgB, null), WEEK).get("value").stringValue()).isEqualTo("SATURDAY");
        assertThat(settings.get(OrganizationSettings.WEEK_STARTS_ON, ScopeRef.organization(orgB))).isEqualTo("SATURDAY");

        // B configures its own.
        assertThat(put(adminB, orgB, WEEK, "ORGANIZATION", orgB, "MONDAY", "\"0\"").getResponse().getStatus()).isEqualTo(200);
        assertThat(settings.get(OrganizationSettings.WEEK_STARTS_ON, ScopeRef.organization(orgA))).isEqualTo("SUNDAY");
        assertThat(settings.get(OrganizationSettings.WEEK_STARTS_ON, ScopeRef.organization(orgB))).isEqualTo("MONDAY");
        assertThat(count("WHERE setting_key = ? AND organization_id = ?", WEEK, orgA)).isEqualTo(1);
        assertThat(count("WHERE setting_key = ? AND organization_id = ?", WEEK, orgB)).isEqualTo(1);
    }

    @Test
    @DisplayName("B's administrator cannot reach A's configuration by any route, and A's value is untouched")
    void anotherOrganizationsConfigurationIsNotReachable() throws Exception {
        String aVersion = etag(put(adminA, orgA, WEEK, "ORGANIZATION", orgA, "SUNDAY", "\"0\""));

        List<MvcResult> attempts = List.of(
                put(adminB, orgB, WEEK, "ORGANIZATION", orgA, "FRIDAY", aVersion),       // A's organization named as B's own
                put(adminB, orgA, WEEK, "ORGANIZATION", orgA, "FRIDAY", aVersion),       // A's place, A's organization
                delete(adminB, orgA, WEEK, "ORGANIZATION", orgA, aVersion),
                put(adminB, orgB, NEAR_EXPIRY, "LOCATION", shopA1, "30", "\"0\""),       // A's shop under B's organization
                send(HttpMethod.GET, adminB, "/api/v1/settings?organizationId=" + orgA, null, null));

        for (MvcResult attempt : attempts) {
            assertThat(attempt.getResponse().getStatus()).as(body(attempt)).isEqualTo(404);
            assertThat(code(attempt)).isEqualTo(NOT_FOUND);
        }
        assertThat(settings.get(OrganizationSettings.WEEK_STARTS_ON, ScopeRef.organization(orgA))).isEqualTo("SUNDAY");
        assertThat(current(orgA, WEEK, orgA)).isEqualTo(aVersion);
    }

    @Test
    @DisplayName("every refusal looks the same - an invented key, an invented place, another organization's place and a missing permission cannot be told apart (rule 16; audit finding)")
    void everyRefusalLooksTheSame() throws Exception {
        put(adminA, orgA, WEEK, "ORGANIZATION", orgA, "SUNDAY", "\"0\"");
        UUID invented = UUID.randomUUID();
        UUID shopOfB = TestIdentities.location(jdbc, orgB, "BS", null, null, "STORE");

        List<MvcResult> refusals = List.of(
                put(adminA, orgA, "organization.week.nonsense", "ORGANIZATION", orgA, "SUNDAY", "\"0\""),   // unknown key
                put(adminA, orgA, NEAR_EXPIRY, "LOCATION", invented, "30", "\"0\""),                          // invented place
                put(adminA, invented, WEEK, "ORGANIZATION", invented, "SUNDAY", "\"0\""),                     // invented organization
                put(adminA, orgA, NEAR_EXPIRY, "LOCATION", shopOfB, "30", "\"0\""),                           // another organization's place
                put(adminB, orgA, WEEK, "ORGANIZATION", orgA, "SUNDAY", "\"0\""),                             // real place, no permission
                put(nobodyA, orgA, WEEK, "ORGANIZATION", orgA, "SUNDAY", "\"0\""),                            // no grants at all
                delete(adminB, orgA, WEEK, "ORGANIZATION", orgA, "\"0\""),
                send(HttpMethod.GET, adminA, "/api/v1/settings?organizationId=" + invented, null, null),      // list: invented organization
                send(HttpMethod.GET, nobodyA, "/api/v1/settings?organizationId=" + orgA, null, null),         // list: nothing readable
                send(HttpMethod.GET, adminB, "/api/v1/settings?organizationId=" + orgA, null, null));         // list: another organization

        String message = node(refusals.getFirst()).get("message").stringValue();
        for (MvcResult refusal : refusals) {
            assertThat(refusal.getResponse().getStatus()).as(body(refusal)).isEqualTo(404);
            assertThat(code(refusal)).isEqualTo(NOT_FOUND);
            assertThat(node(refusal).get("message").stringValue()).as("not even the wording differs").isEqualTo(message);
        }
    }

    // ---------------------------------------------------------------- inheritance down the places

    @Test
    @DisplayName("the most specific place wins: location, else org unit, else organization, else default")
    void locationOverridesOrgUnitOverridesOrganization() throws Exception {
        ScopeRef organization = ScopeRef.organization(orgA);
        ScopeRef unit = ScopeRef.orgUnit(orgUnitA);
        ScopeRef shop1 = ScopeRef.location(shopA1);
        ScopeRef shop2 = ScopeRef.location(shopA2);
        assertThat(settings.get(TestSettings.ANYWHERE, shop1)).as("default").isEqualTo(7);

        put(adminA, orgA, NEAR_EXPIRY, "ORGANIZATION", orgA, "14", "\"0\"");
        assertThat(settings.get(TestSettings.ANYWHERE, shop1)).as("inherited from the organization").isEqualTo(14);

        put(adminA, orgA, NEAR_EXPIRY, "ORG_UNIT", orgUnitA, "21", "\"0\"");
        assertThat(settings.get(TestSettings.ANYWHERE, shop1)).as("inherited from the org unit").isEqualTo(21);
        assertThat(settings.get(TestSettings.ANYWHERE, organization)).as("the organization is unchanged").isEqualTo(14);

        put(adminA, orgA, NEAR_EXPIRY, "LOCATION", shopA1, "30", "\"0\"");
        assertThat(settings.get(TestSettings.ANYWHERE, shop1)).as("its own").isEqualTo(30);
        assertThat(settings.get(TestSettings.ANYWHERE, shop2)).as("a sibling does not borrow it").isEqualTo(21);
        assertThat(settings.get(TestSettings.ANYWHERE, unit)).isEqualTo(21);

        JsonNode atShop1 = byKey(list(adminA, orgA, new ScopeRef(ScopeType.LOCATION, shopA1)), NEAR_EXPIRY);
        assertThat(atShop1.get("value").intValue()).isEqualTo(30);
        assertThat(atShop1.get("source").get("kind").stringValue()).isEqualTo("LOCATION");
        JsonNode atShop2 = byKey(list(adminA, orgA, new ScopeRef(ScopeType.LOCATION, shopA2)), NEAR_EXPIRY);
        assertThat(atShop2.get("value").intValue()).isEqualTo(21);
        assertThat(atShop2.get("source").get("kind").stringValue()).isEqualTo("ORG_UNIT");
        assertThat(longOf(atShop2, "version")).as("nothing stored at shop 2 itself").isZero();

        assertThat(delete(adminA, orgA, NEAR_EXPIRY, "LOCATION", shopA1, current(orgA, NEAR_EXPIRY, shopA1))
                .getResponse().getStatus()).isEqualTo(204);
        assertThat(settings.get(TestSettings.ANYWHERE, shop1)).as("falls back to the org unit").isEqualTo(21);
    }

    @Test
    @DisplayName("asking about a place that does not exist reads the default - it never throws and never borrows another's value")
    void unknownPlaceReadsTheDefault() throws Exception {
        put(adminA, orgA, NEAR_EXPIRY, "ORGANIZATION", orgA, "14", "\"0\"");

        assertThat(settings.get(TestSettings.ANYWHERE, ScopeRef.location(UUID.randomUUID()))).isEqualTo(7);
        assertThat(settings.get(TestSettings.ANYWHERE, ScopeRef.organization(UUID.randomUUID()))).isEqualTo(7);
    }

    @Test
    @DisplayName("a stored value the definition no longer accepts is skipped in favour of the next place up - never the looser default (audit finding)")
    void invalidStoredValueFallsToTheNextPlaceUp() throws Exception {
        // Seeded by raw SQL: the API would have refused 999 (the setting allows 1..90), as an older definition might not have.
        seedRow(orgA, NEAR_EXPIRY, "ORGANIZATION", orgA, "14");
        seedRow(orgA, NEAR_EXPIRY, "LOCATION", shopA1, "999");

        assertThat(settings.get(TestSettings.ANYWHERE, ScopeRef.location(shopA1))).isEqualTo(14);
        JsonNode atShop = byKey(list(adminA, orgA, new ScopeRef(ScopeType.LOCATION, shopA1)), NEAR_EXPIRY);
        assertThat(atShop.get("value").intValue()).isEqualTo(14);
        assertThat(atShop.get("source").get("kind").stringValue()).isEqualTo("ORGANIZATION");
    }

    @Test
    @DisplayName("Settings.get on rows seeded by raw SQL: it reads this organization's values and only those")
    void settingsGetReadsRowsSeededBySql() {
        seedRow(orgA, NEAR_EXPIRY, "ORGANIZATION", orgA, "11");
        // An inconsistent row - it claims organization B but names A's shop. Reads of A's shop must not pick it up.
        seedRow(orgB, NEAR_EXPIRY, "LOCATION", shopA1, "45");

        assertThat(settings.get(TestSettings.ANYWHERE, ScopeRef.location(shopA1))).isEqualTo(11);
        assertThat(settings.get(TestSettings.ANYWHERE, ScopeRef.organization(orgB))).isEqualTo(7);
    }

    // ---------------------------------------------------------------- permission AND scope

    @Test
    @DisplayName("seeing a setting is not changing it: a reader sees it read-only and a change is refused with 403")
    void readerCannotChange() throws Exception {
        JsonNode week = byKey(list(readerA, orgA, null), WEEK);
        MvcResult attempt = put(readerA, orgA, WEEK, "ORGANIZATION", orgA, "SUNDAY", "\"0\"");

        assertThat(boolOf(week, "manageable")).isFalse();
        assertThat(attempt.getResponse().getStatus()).isEqualTo(403);
        assertThat(count("WHERE organization_id = ?", orgA)).isZero();
    }

    @Test
    @DisplayName("a setting that loosens a control is decided above the place: a branch manager sees it but can neither set nor revert it for their own branch (audit finding on revert)")
    void decidedAtTheContainer() throws Exception {
        JsonNode atShop1 = list(branchManagerA1, orgA, new ScopeRef(ScopeType.LOCATION, shopA1));
        assertThat(boolOf(byKey(atShop1, NEAR_EXPIRY), "manageable")).as("an ordinary preference: theirs to set").isTrue();
        assertThat(boolOf(byKey(atShop1, LOOSENED), "manageable")).as("decided above the place").isFalse();

        assertThat(put(branchManagerA1, orgA, NEAR_EXPIRY, "LOCATION", shopA1, "10", "\"0\"").getResponse().getStatus()).isEqualTo(200);
        MvcResult own = putRaw(branchManagerA1, orgA, LOOSENED, "LOCATION", shopA1, true, "\"0\"");
        MvcResult byTheOrganization = putRaw(adminA, orgA, LOOSENED, "LOCATION", shopA1, true, "\"0\"");
        assertThat(own.getResponse().getStatus()).as(body(own)).isEqualTo(403);
        assertThat(byTheOrganization.getResponse().getStatus()).as(body(byTheOrganization)).isEqualTo(200);

        MvcResult revert = delete(branchManagerA1, orgA, LOOSENED, "LOCATION", shopA1, etag(byTheOrganization));
        assertThat(revert.getResponse().getStatus()).as(body(revert)).isEqualTo(403);
        assertThat(count("WHERE organization_id = ? AND setting_key = ?", orgA, LOOSENED)).isEqualTo(1);
    }

    @Test
    @DisplayName("a branch manager cannot configure a branch they hold nothing at")
    void branchManagerStaysAtTheirBranch() throws Exception {
        MvcResult other = put(branchManagerA1, orgA, NEAR_EXPIRY, "LOCATION", shopA2, "10", "\"0\"");
        MvcResult wholeOrganization = put(branchManagerA1, orgA, NEAR_EXPIRY, "ORGANIZATION", orgA, "10", "\"0\"");

        assertThat(other.getResponse().getStatus()).isEqualTo(404);
        assertThat(wholeOrganization.getResponse().getStatus()).isEqualTo(404);
        assertThat(count("WHERE organization_id = ?", orgA)).isZero();
    }

    @Test
    @DisplayName("a super admin may configure any organization that exists - and creates no row for one that does not, even when the ids match (audit finding)")
    void superAdmin() throws Exception {
        String root = "Bearer " + tokens.issue(PrincipalType.STAFF, TestIdentities.superAdmin(jdbc));
        UUID nobodys = UUID.randomUUID();

        assertThat(put(root, orgB, WEEK, "ORGANIZATION", orgB, "SUNDAY", "\"0\"").getResponse().getStatus()).isEqualTo(200);
        assertThat(boolOf(byKey(list(root, orgB, null), WEEK), "manageable")).isTrue();
        // With the same id in both places only the existence check can refuse this.
        MvcResult invented = put(root, nobodys, WEEK, "ORGANIZATION", nobodys, "SUNDAY", "\"0\"");

        assertThat(invented.getResponse().getStatus()).isEqualTo(404);
        assertThat(code(invented)).isEqualTo(NOT_FOUND);
        assertThat(count("WHERE organization_id = ?", nobodys)).isZero();
    }

    // ---------------------------------------------------------------- reverting, audit, races

    @Test
    @DisplayName("reverting removes the value and the setting inherits again; reverting nothing is not an error")
    void revert() throws Exception {
        String saved = etag(put(adminA, orgA, WEEK, "ORGANIZATION", orgA, "SUNDAY", "\"0\""));

        MvcResult stale = delete(adminA, orgA, WEEK, "ORGANIZATION", orgA, "\"0\"");
        MvcResult reverted = delete(adminA, orgA, WEEK, "ORGANIZATION", orgA, saved);
        MvcResult again = delete(adminA, orgA, WEEK, "ORGANIZATION", orgA, "\"0\"");

        assertThat(stale.getResponse().getStatus()).isEqualTo(412);
        assertThat(reverted.getResponse().getStatus()).isEqualTo(204);
        assertThat(again.getResponse().getStatus()).isEqualTo(204);
        assertThat(settings.get(OrganizationSettings.WEEK_STARTS_ON, ScopeRef.organization(orgA))).isEqualTo("SATURDAY");
        assertThat(byKey(list(adminA, orgA, null), WEEK).get("source").get("kind").stringValue()).isEqualTo("DEFAULT");
    }

    @Test
    @DisplayName("every change and every revert is audited with who, which organization, which place, before and after")
    void changesAreAudited() throws Exception {
        String v1 = etag(put(adminA, orgA, WEEK, "ORGANIZATION", orgA, "SUNDAY", "\"0\""));
        String v2 = etag(put(adminA, orgA, WEEK, "ORGANIZATION", orgA, "MONDAY", v1));
        delete(adminA, orgA, WEEK, "ORGANIZATION", orgA, v2);

        List<Map<String, Object>> entries = jdbc.queryForList("""
                SELECT action, after_state ->> 'from' AS before, after_state ->> 'to' AS after,
                       after_state ->> 'scopeType' AS scope_type, actor_id
                FROM platform.audit_log
                WHERE action IN ('PLATFORM.SETTING_CHANGED', 'PLATFORM.SETTING_REVERTED')
                  AND after_state ->> 'organizationId' = ? AND after_state ->> 'key' = ?
                ORDER BY id
                """, orgA.toString(), WEEK);

        assertThat(entries).extracting(e -> e.get("action")).containsExactly(
                "PLATFORM.SETTING_CHANGED", "PLATFORM.SETTING_CHANGED", "PLATFORM.SETTING_REVERTED");
        assertThat(entries).extracting(e -> e.get("before")).containsExactly(null, "SUNDAY", "MONDAY");
        assertThat(entries).extracting(e -> e.get("after")).containsExactly("SUNDAY", "MONDAY", null);
        assertThat(entries).extracting(e -> e.get("scope_type")).containsOnly("ORGANIZATION");
        assertThat(entries).extracting(e -> e.get("actor_id")).doesNotContainNull();
    }

    @Test
    @DisplayName("eight administrators saving the first value at once, behind a barrier: exactly one wins")
    void firstSaveRace() throws Exception {
        List<Integer> statuses = race(8, i -> () ->
                put(adminA, orgA, NEAR_EXPIRY, "ORGANIZATION", orgA, String.valueOf(10 + i), "\"0\"").getResponse().getStatus());

        assertThat(statuses.stream().filter(s -> s == 200)).hasSize(1);
        assertThat(statuses.stream().filter(s -> s == 412)).hasSize(7);
        assertThat(count("WHERE organization_id = ? AND setting_key = ?", orgA, NEAR_EXPIRY)).isEqualTo(1);
    }

    @Test
    @DisplayName("eight administrators changing a value from the same version at once: exactly one wins (audit: the SQL version guard was untested)")
    void updateRace() throws Exception {
        String seen = etag(put(adminA, orgA, NEAR_EXPIRY, "ORGANIZATION", orgA, "20", "\"0\""));

        List<Integer> statuses = race(8, i -> () ->
                put(adminA, orgA, NEAR_EXPIRY, "ORGANIZATION", orgA, String.valueOf(30 + i), seen).getResponse().getStatus());

        assertThat(statuses.stream().filter(s -> s == 200)).hasSize(1);
        assertThat(statuses.stream().filter(s -> s == 412)).hasSize(7);
    }

    // ---------------------------------------------------------------- helpers

    /** Runs {@code count} callables that all start at the same instant, and returns their results in order. */
    private <T> List<T> race(int count, IntFunction<Callable<T>> task) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(count);
        CountDownLatch ready = new CountDownLatch(count);
        CountDownLatch go = new CountDownLatch(1);
        try {
            List<Future<T>> futures = new ArrayList<>();
            for (int i = 0; i < count; i++) {
                Callable<T> work = task.apply(i);
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    go.await();
                    return work.call();
                }));
            }
            ready.await();
            go.countDown();
            List<T> results = new ArrayList<>();
            for (Future<T> future : futures) {
                results.add(future.get());
            }
            return results;
        } finally {
            pool.shutdownNow();
        }
    }

    private void seedRow(UUID organization, String key, String scopeType, UUID scopeId, String jsonValue) {
        jdbc.update("INSERT INTO platform.setting_value (organization_id, setting_key, scope_type, scope_id, value) VALUES (?, ?, ?, ?, ?::jsonb)",
                organization, key, scopeType, scopeId, jsonValue);
    }

    private int auditCount(UUID organization, String key) {
        return jdbc.queryForObject("""
                SELECT count(*) FROM platform.audit_log WHERE action LIKE 'PLATFORM.SETTING_%'
                AND after_state ->> 'organizationId' = ? AND after_state ->> 'key' = ?
                """, Integer.class, organization.toString(), key);
    }

    /** The version the database holds for a value, quoted the way If-Match wants it. */
    private String current(UUID organization, String key, UUID scopeId) {
        return "\"" + jdbc.queryForObject("SELECT version FROM platform.setting_value WHERE organization_id = ? AND setting_key = ?"
                + " AND scope_id = ?", Long.class, organization, key, scopeId) + "\"";
    }

    private String bearerFor(UUID organization, String scopeType, UUID scopeId, String... permissions) {
        UUID account = TestIdentities.account(jdbc, "set", organization);
        UUID role = TestIdentities.role(jdbc, "SETROLE", "Settings role", organization, permissions);
        TestIdentities.assign(jdbc, account, role, scopeType, scopeId);
        return "Bearer " + tokens.issue(PrincipalType.STAFF, account);
    }

    private JsonNode list(String bearer, UUID organization, ScopeRef scope) throws Exception {
        String path = "/api/v1/settings?organizationId=" + organization
                + (scope == null ? "" : "&scopeType=" + scope.type() + "&scopeId=" + scope.id());
        MvcResult result = send(HttpMethod.GET, bearer, path, null, null);
        assertThat(result.getResponse().getStatus()).as(body(result)).isEqualTo(200);
        return node(result);
    }

    private MvcResult put(String bearer, UUID organization, String key, String scopeType, UUID scopeId, String value,
                          String ifMatch) throws Exception {
        return putRaw(bearer, organization, key, scopeType, scopeId, value, ifMatch);
    }

    private MvcResult putRaw(String bearer, UUID organization, String key, String scopeType, UUID scopeId, Object value,
                             String ifMatch) throws Exception {
        String payload = json.writeValueAsString(Map.of("scopeType", scopeType, "scopeId", scopeId.toString(), "value",
                value instanceof String text && text.matches("\\d+") ? Integer.valueOf(text) : value));
        return send(HttpMethod.PUT, bearer, "/api/v1/settings/" + key + "?organizationId=" + organization, payload, ifMatch);
    }

    /** The value is written into the JSON as given (a number literal such as 1e400 that Map.of would not carry). */
    private MvcResult putRawJson(String bearer, UUID organization, String key, String scopeType, UUID scopeId, String jsonLiteral,
                                 String ifMatch) throws Exception {
        String payload = "{\"scopeType\":\"" + scopeType + "\",\"scopeId\":\"" + scopeId + "\",\"value\":" + jsonLiteral + "}";
        return send(HttpMethod.PUT, bearer, "/api/v1/settings/" + key + "?organizationId=" + organization, payload, ifMatch);
    }

    private MvcResult delete(String bearer, UUID organization, String key, String scopeType, UUID scopeId, String ifMatch)
            throws Exception {
        return send(HttpMethod.DELETE, bearer, "/api/v1/settings/" + key + "?organizationId=" + organization
                + "&scopeType=" + scopeType + "&scopeId=" + scopeId, null, ifMatch);
    }

    private MvcResult send(HttpMethod method, String bearer, String path, String payload, String ifMatch) throws Exception {
        MockHttpServletRequestBuilder request = MockMvcRequestBuilders.request(method, path)
                .header(HttpHeaders.AUTHORIZATION, bearer).contentType(MediaType.APPLICATION_JSON);
        if (ifMatch != null) {
            request.header(HttpHeaders.IF_MATCH, ifMatch);
        }
        if (payload != null) {
            request.content(payload);
        }
        return mvc.perform(request).andReturn();
    }

    private static String etag(MvcResult result) {
        return result.getResponse().getHeader("ETag");
    }

    private JsonNode node(MvcResult result) throws Exception {
        return json.readTree(result.getResponse().getContentAsString());
    }

    private String body(MvcResult result) throws Exception {
        return result.getResponse().getContentAsString();
    }

    private String code(MvcResult result) throws Exception {
        return node(result).get("code").stringValue();
    }

    /** Strict accessors: the field must really be a number / boolean, so a missing or mistyped field cannot read as 0 / false. */
    private static long longOf(JsonNode node, String field) {
        assertThat(node.get(field)).as(field).isNotNull();
        assertThat(node.get(field).isNumber()).as(field + " is a number").isTrue();
        return node.get(field).longValue();
    }

    private static boolean boolOf(JsonNode node, String field) {
        assertThat(node.get(field)).as(field).isNotNull();
        assertThat(node.get(field).isBoolean()).as(field + " is a boolean").isTrue();
        return node.get(field).booleanValue();
    }

    private static JsonNode byKey(JsonNode list, String key) {
        for (JsonNode item : list) {
            if (item.get("key").stringValue().equals(key)) {
                return item;
            }
        }
        throw new AssertionError("setting " + key + " is not in the list: " + list);
    }

    private int count(String where, Object... args) {
        return jdbc.queryForObject("SELECT count(*) FROM platform.setting_value " + where, Integer.class, args);
    }
}
