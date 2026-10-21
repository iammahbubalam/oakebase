package com.oakebase.accounting;

import com.oakebase.accounting.api.query.AccountDetermination;
import com.oakebase.accounting.api.type.AccountRole;
import com.oakebase.accounting.api.type.PostingContext;
import com.oakebase.accounting.api.view.Determination;
import com.oakebase.platform.api.error.DomainException;
import com.oakebase.support.AbstractIntegrationTest;
import com.oakebase.support.TestIdentities;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * {@code AccountDetermination}, the published answer to "which account does this posting use" (core plan 43, X1),
 * exercised directly and seeded with raw SQL so the rules under test were not built by the code under test. The heart of
 * it: with no rule the answer is today's role account; a rule redirects only the situations it names; and another
 * organization's rules never apply.
 */
@DisplayName("account determination")
class AccountDeterminationIT extends AbstractIntegrationTest {

    @Autowired
    private AccountDetermination determination;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private jakarta.persistence.EntityManagerFactory entityManagerFactory;

    private UUID orgA;
    private UUID orgB;
    private UUID unit;
    private UUID shop1;
    private UUID shop2;
    private UUID revenue;          // the account mapped to SALES_REVENUE in A
    private UUID milkRevenue;
    private UUID gheeRevenue;
    private UUID shopRevenue;
    private UUID cash;             // the account mapped to CASH in A
    private UUID tillShop1;
    private UUID revenueB;
    private UUID milkRevenueB;
    private final UUID milk = UUID.randomUUID();
    private final UUID ghee = UUID.randomUUID();

    @BeforeEach
    void seed() {
        orgA = TestIdentities.organization(jdbc, "DTA");
        orgB = TestIdentities.organization(jdbc, "DTB");
        unit = TestIdentities.orgUnit(jdbc, orgA, "RGN", null);
        shop1 = TestIdentities.location(jdbc, orgA, "S1", null, unit, "STORE");
        shop2 = TestIdentities.location(jdbc, orgA, "S2", null, null, "STORE");

        revenue = account(orgA, "4100", "INCOME", "CREDIT", "SALES_REVENUE");
        milkRevenue = account(orgA, "4110", "INCOME", "CREDIT", null);
        gheeRevenue = account(orgA, "4120", "INCOME", "CREDIT", null);
        shopRevenue = account(orgA, "4130", "INCOME", "CREDIT", null);
        cash = account(orgA, "1110", "ASSET", "DEBIT", "CASH");
        tillShop1 = account(orgA, "1111", "ASSET", "DEBIT", null);
        revenueB = account(orgB, "4100", "INCOME", "CREDIT", "SALES_REVENUE");
        milkRevenueB = account(orgB, "4110", "INCOME", "CREDIT", null);
    }

    private UUID account(UUID organization, String code, String type, String normal, String role) {
        return jdbc.queryForObject("""
                INSERT INTO accounting.account (organization_id, code, name, account_type, normal_balance, role)
                VALUES (?, ?, ?, ?, ?, ?) RETURNING id
                """, UUID.class, organization, code, "Account " + code, type, normal, role);
    }

    private UUID rule(UUID organization, String role, UUID location, UUID orgUnit, UUID category, String payment,
                      String reason, UUID account) {
        return jdbc.queryForObject("""
                INSERT INTO accounting.posting_rule (organization_id, role, location_id, org_unit_id, product_category_id,
                                                     payment_method, reason_code, account_id)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?) RETURNING id
                """, UUID.class, organization, role, location, orgUnit, category, payment, reason, account);
    }

    private Determination resolve(UUID organization, AccountRole role, PostingContext context) {
        return determination.resolve(organization, role, context);
    }

    // ---------------------------------------------------------------- no rule: today's behaviour

    @Test
    @DisplayName("with no rule the answer is the account mapped to the role, whatever the situation - today's behaviour exactly")
    void noRuleIsTheRoleAccount() {
        for (PostingContext context : new PostingContext[]{PostingContext.none(), PostingContext.at(shop1),
                PostingContext.none().withProductCategory(milk).withPaymentMethod("cash").withReason("RECOUNT")}) {
            Determination found = resolve(orgA, AccountRole.SALES_REVENUE, context);

            assertThat(found.accountId()).isEqualTo(revenue);
            assertThat(found.ruleId()).isNull();
            assertThat(found.explanation()).contains("no posting rule fits").contains("SALES_REVENUE");
        }
        assertThat(resolve(orgA, AccountRole.CASH, PostingContext.at(shop1)).accountId()).isEqualTo(cash);
    }

    @Test
    @DisplayName("an unmapped role is empty from find and ACCOUNT_ROLE_NOT_MAPPED from resolve; an archived mapped account counts as unmapped")
    void unmappedRole() {
        assertThat(determination.find(orgA, AccountRole.COGS, PostingContext.none())).isEmpty();
        assertThatThrownBy(() -> determination.resolve(orgA, AccountRole.COGS, PostingContext.none()))
                .isInstanceOfSatisfying(DomainException.class, e -> {
                    assertThat(e.errorCode().code()).isEqualTo("ACCOUNTING.ACCOUNT_ROLE_NOT_MAPPED");
                    assertThat(e.getMessage()).contains("COGS");
                });

        jdbc.update("UPDATE accounting.account SET status = 'ARCHIVED' WHERE id = ?", revenue);
        assertThat(determination.find(orgA, AccountRole.SALES_REVENUE, PostingContext.none())).isEmpty();
    }

    @Test
    @DisplayName("a null situation is no situation: it answers (default or a rule with no use for it) and never throws, with or without rules")
    void nullContext() {
        assertThat(determination.find(orgA, AccountRole.SALES_REVENUE, null).orElseThrow().accountId()).isEqualTo(revenue);

        rule(orgA, "SALES_REVENUE", null, null, milk, null, null, milkRevenue);

        assertThat(determination.find(orgA, AccountRole.SALES_REVENUE, null).orElseThrow().accountId())
                .as("a rule exists but nothing in the situation fits it").isEqualTo(revenue);
    }

    @Test
    @DisplayName("a role mapped to a heading is unmapped, as LedgerQuery says - the default is that one definition, not a copy")
    void headingIsNotADefault() {
        UUID cogs = account(orgA, "5100", "EXPENSE", "DEBIT", "COGS");
        assertThat(determination.find(orgA, AccountRole.COGS, PostingContext.none()).orElseThrow().accountId()).isEqualTo(cogs);

        jdbc.update("UPDATE accounting.account SET is_postable = false WHERE id = ?", cogs);

        assertThat(determination.find(orgA, AccountRole.COGS, PostingContext.none())).isEmpty();
    }

    // ---------------------------------------------------------------- asking about several situations at once

    @Test
    @DisplayName("findAll answers every distinct situation from one read of the rules - the same answers as asking one by one (core plan 43, X1c)")
    void findAllAnswersLikeFind() {
        UUID milkRule = rule(orgA, "SALES_REVENUE", null, null, milk, null, null, milkRevenue);
        PostingContext milkSale = PostingContext.none().withProductCategory(milk);
        PostingContext gheeSale = PostingContext.none().withProductCategory(ghee);
        PostingContext plain = PostingContext.none();

        var all = determination.findAll(orgA, AccountRole.SALES_REVENUE, java.util.Arrays.asList(milkSale, gheeSale, plain, milkSale, null));

        assertThat(all).containsOnlyKeys(milkSale, gheeSale, plain);
        assertThat(all.get(milkSale).orElseThrow().ruleId()).isEqualTo(milkRule);
        assertThat(all.get(gheeSale).orElseThrow().accountId()).isEqualTo(revenue);
        assertThat(all.get(plain).orElseThrow().accountId()).isEqualTo(revenue);
        for (PostingContext situation : all.keySet()) {
            assertThat(all.get(situation)).isEqualTo(determination.find(orgA, AccountRole.SALES_REVENUE, situation));
        }
        assertThat(determination.findAll(orgA, AccountRole.COGS, List.of(plain)).get(plain)).as("an unmapped role is empty").isEmpty();
    }

    @Test
    @DisplayName("the cost does not grow with the number of situations: the rules are read once, and a control role reads none (audit finding: 2 statements per category)")
    void rulesAreReadOncePerCall() {
        rule(orgA, "SALES_REVENUE", null, null, milk, null, null, milkRevenue);
        List<PostingContext> manyCategories = java.util.stream.IntStream.range(0, 8)
                .mapToObj(i -> PostingContext.none().withProductCategory(UUID.randomUUID())).toList();

        long one = com.oakebase.support.StatementCount.of(entityManagerFactory,
                () -> determination.findAll(orgA, AccountRole.SALES_REVENUE, manyCategories.subList(0, 1))).statements();
        long eight = com.oakebase.support.StatementCount.of(entityManagerFactory,
                () -> determination.findAll(orgA, AccountRole.SALES_REVENUE, manyCategories)).statements();
        long control = com.oakebase.support.StatementCount.of(entityManagerFactory,
                () -> determination.findAll(orgA, AccountRole.AR_CONTROL, manyCategories)).statements();

        assertThat(eight).as("eight situations cost what one does").isEqualTo(one);
        assertThat(control).as("a control role reads no rules - only the mapped account, once").isEqualTo(1);
    }

    @Test
    @DisplayName("eight situations that all hit the same rule fetch that rule's account once, not eight times")
    void aWinningRulesAccountIsFetchedOncePerCall() {
        rule(orgA, "SALES_REVENUE", shop1, null, null, null, null, milkRevenue);
        List<PostingContext> atTheShop = java.util.stream.IntStream.range(0, 8)
                .mapToObj(i -> PostingContext.at(shop1).withProductCategory(UUID.randomUUID())).toList();

        long one = com.oakebase.support.StatementCount.of(entityManagerFactory,
                () -> determination.findAll(orgA, AccountRole.SALES_REVENUE, atTheShop.subList(0, 1))).statements();
        long eight = com.oakebase.support.StatementCount.of(entityManagerFactory,
                () -> determination.findAll(orgA, AccountRole.SALES_REVENUE, atTheShop)).statements();

        assertThat(eight).isEqualTo(one);
        assertThat(determination.findAll(orgA, AccountRole.SALES_REVENUE, atTheShop).values())
                .allSatisfy(found -> assertThat(found.orElseThrow().accountId()).isEqualTo(milkRevenue));
    }

    @Test
    @DisplayName("a caller that passes the org unit its document was stamped with saves the resolver a lookup of the location's current unit - and gets the same answer")
    void aStampedOrgUnitAvoidsTheLookup() {
        UUID rule = rule(orgA, "SALES_REVENUE", null, unit, null, null, null, milkRevenue);
        PostingContext derived = PostingContext.at(shop1);
        PostingContext stamped = PostingContext.at(shop1).withOrgUnit(unit);

        var withLookup = com.oakebase.support.StatementCount.of(entityManagerFactory,
                () -> determination.find(orgA, AccountRole.SALES_REVENUE, derived));
        var withStamp = com.oakebase.support.StatementCount.of(entityManagerFactory,
                () -> determination.find(orgA, AccountRole.SALES_REVENUE, stamped));

        assertThat(withLookup.result().orElseThrow().ruleId()).isEqualTo(rule);
        assertThat(withStamp.result().orElseThrow().ruleId()).isEqualTo(rule);
        assertThat(withStamp.statements()).as("no location lookup when the stamp is given").isLessThan(withLookup.statements());
    }

    // ---------------------------------------------------------------- a rule redirects only what it names

    @Test
    @DisplayName("a rule redirects the situation it names and nothing else")
    void ruleRedirectsOnlyItsSituation() {
        UUID rule = rule(orgA, "SALES_REVENUE", null, null, milk, null, null, milkRevenue);

        Determination milkSale = resolve(orgA, AccountRole.SALES_REVENUE, PostingContext.none().withProductCategory(milk));
        assertThat(milkSale.accountId()).isEqualTo(milkRevenue);
        assertThat(milkSale.ruleId()).isEqualTo(rule);
        assertThat(milkSale.explanation()).contains("category = " + milk).contains("4110");
        assertThat(resolve(orgA, AccountRole.SALES_REVENUE, PostingContext.none().withProductCategory(ghee)).accountId())
                .isEqualTo(revenue);
        assertThat(resolve(orgA, AccountRole.SALES_REVENUE, PostingContext.none()).accountId()).isEqualTo(revenue);
        assertThat(resolve(orgA, AccountRole.CASH, PostingContext.none().withProductCategory(milk)).accountId())
                .as("a rule is for its own role").isEqualTo(cash);
    }

    @Test
    @DisplayName("the most specific rule wins: two conditions beat one, and precedence breaks a tie in favour of the location")
    void mostSpecificWins() {
        rule(orgA, "SALES_REVENUE", null, null, milk, null, null, milkRevenue);
        UUID shopOnly = rule(orgA, "SALES_REVENUE", shop1, null, null, null, null, shopRevenue);
        UUID shopMilkCash = rule(orgA, "SALES_REVENUE", shop1, null, milk, "CASH", null, gheeRevenue);

        // shop 1 + milk: the shop rule and the milk rule tie on one condition; the location outranks the category
        assertThat(resolve(orgA, AccountRole.SALES_REVENUE, PostingContext.at(shop1).withProductCategory(milk)).ruleId())
                .isEqualTo(shopOnly);
        // shop 1 + milk + cash: three conditions beat one
        assertThat(resolve(orgA, AccountRole.SALES_REVENUE,
                PostingContext.at(shop1).withProductCategory(milk).withPaymentMethod("CASH")).ruleId()).isEqualTo(shopMilkCash);
        // shop 2 + milk: only the milk rule fits
        assertThat(resolve(orgA, AccountRole.SALES_REVENUE, PostingContext.at(shop2).withProductCategory(milk)).accountId())
                .isEqualTo(milkRevenue);
    }

    @Test
    @DisplayName("settlement accounts by payment method and place: a till per shop, the pooled cash account elsewhere")
    void tillPerShop() {
        UUID rule = rule(orgA, "CASH", shop1, null, null, "CASH", null, tillShop1);

        assertThat(resolve(orgA, AccountRole.CASH, PostingContext.at(shop1).withPaymentMethod("CASH")).ruleId()).isEqualTo(rule);
        assertThat(resolve(orgA, AccountRole.CASH, PostingContext.at(shop2).withPaymentMethod("CASH")).accountId()).isEqualTo(cash);
        assertThat(resolve(orgA, AccountRole.CASH, PostingContext.at(shop1).withPaymentMethod("BANK_TRANSFER")).accountId())
                .isEqualTo(cash);
    }

    @Test
    @DisplayName("a rule on an org unit applies to a location that unit answers for, when the caller names only the location")
    void orgUnitIsDerivedFromTheLocation() {
        UUID rule = rule(orgA, "SALES_REVENUE", null, unit, null, null, null, shopRevenue);

        assertThat(resolve(orgA, AccountRole.SALES_REVENUE, PostingContext.at(shop1)).ruleId()).isEqualTo(rule);
        assertThat(resolve(orgA, AccountRole.SALES_REVENUE, PostingContext.at(shop2)).accountId())
                .as("shop 2 answers to no unit").isEqualTo(revenue);
        assertThat(resolve(orgA, AccountRole.SALES_REVENUE, PostingContext.at(shop2).withOrgUnit(unit)).ruleId())
                .as("a caller that names the unit is believed").isEqualTo(rule);
        assertThat(resolve(orgA, AccountRole.SALES_REVENUE, PostingContext.at(shop1).withOrgUnit(UUID.randomUUID())).accountId())
                .as("an explicit other unit is not overridden by the location's").isEqualTo(revenue);
    }

    @Test
    @DisplayName("an archived rule no longer applies; brought back, it does again")
    void archivedRulesAreIgnored() {
        UUID rule = rule(orgA, "SALES_REVENUE", null, null, milk, null, null, milkRevenue);
        PostingContext sale = PostingContext.none().withProductCategory(milk);

        jdbc.update("UPDATE accounting.posting_rule SET status = 'ARCHIVED' WHERE id = ?", rule);
        assertThat(resolve(orgA, AccountRole.SALES_REVENUE, sale).accountId()).isEqualTo(revenue);

        jdbc.update("UPDATE accounting.posting_rule SET status = 'ACTIVE' WHERE id = ?", rule);
        assertThat(resolve(orgA, AccountRole.SALES_REVENUE, sale).accountId()).isEqualTo(milkRevenue);
    }

    // ---------------------------------------------------------------- organization first

    @Test
    @DisplayName("another organization's rules never apply, and each organization resolves its own")
    void organizationsAreIndependent() {
        rule(orgB, "SALES_REVENUE", null, null, milk, null, null, milkRevenueB);
        PostingContext sale = PostingContext.none().withProductCategory(milk);

        assertThat(resolve(orgA, AccountRole.SALES_REVENUE, sale).accountId()).as("A has no milk rule").isEqualTo(revenue);
        assertThat(resolve(orgB, AccountRole.SALES_REVENUE, sale).accountId()).as("B has its own").isEqualTo(milkRevenueB);

        UUID aRule = rule(orgA, "SALES_REVENUE", null, null, milk, null, null, milkRevenue);
        assertThat(resolve(orgA, AccountRole.SALES_REVENUE, sale).ruleId()).isEqualTo(aRule);
        assertThat(resolve(orgB, AccountRole.SALES_REVENUE, sale).accountId()).isEqualTo(milkRevenueB);
    }

    @Test
    @DisplayName("a location of another organization never yields an org unit to match on")
    void foreignLocationDerivesNothing() {
        UUID foreignUnit = TestIdentities.orgUnit(jdbc, orgB, "FU", null);
        UUID foreignShop = TestIdentities.location(jdbc, orgB, "FS", null, foreignUnit, "STORE");
        rule(orgA, "SALES_REVENUE", null, unit, null, null, null, shopRevenue);
        // The service would never save this - a rule in A naming B's org unit - but a repair script could. Even then B's
        // location must not hand A's rule the unit it asks for.
        rule(orgA, "SALES_REVENUE", null, foreignUnit, null, "CASH", null, milkRevenue);

        assertThat(resolve(orgA, AccountRole.SALES_REVENUE, PostingContext.at(foreignShop).withPaymentMethod("CASH")).accountId())
                .isEqualTo(revenue);
        assertThat(resolve(orgA, AccountRole.SALES_REVENUE, PostingContext.at(foreignShop)).accountId()).isEqualTo(revenue);
    }

    // ---------------------------------------------------------------- a rule is never skipped silently

    @Test
    @DisplayName("a winning rule whose account has been archived, made a heading or made system-only fails loudly, naming the rule")
    void unusableRuleAccountFailsLoudly() {
        UUID rule = rule(orgA, "SALES_REVENUE", null, null, milk, null, null, milkRevenue);
        PostingContext sale = PostingContext.none().withProductCategory(milk);

        for (String breakIt : new String[]{
                "UPDATE accounting.account SET status = 'ARCHIVED' WHERE id = ?",
                "UPDATE accounting.account SET is_postable = false WHERE id = ?",
                "UPDATE accounting.account SET posting_restriction = 'SYSTEM_ONLY' WHERE id = ?"}) {
            jdbc.update(breakIt, milkRevenue);

            assertThatThrownBy(() -> determination.find(orgA, AccountRole.SALES_REVENUE, sale))
                    .as(breakIt)
                    .isInstanceOfSatisfying(DomainException.class, e -> {
                        assertThat(e.errorCode().code()).isEqualTo("ACCOUNTING.POSTING_RULE_ACCOUNT_UNUSABLE");
                        assertThat(e.getMessage()).contains(rule.toString());
                    });
            jdbc.update("UPDATE accounting.account SET status = 'ACTIVE', is_postable = true WHERE id = ?", milkRevenue);
            // the restriction only ever tightens, so the third case leaves the account system-only for the rest
            if (breakIt.contains("SYSTEM_ONLY")) {
                break;
            }
        }
    }

    @Test
    @DisplayName("the rule's account must still be the role's type: a type change cannot happen, but a wrong-type row is refused when applied")
    void wrongTypeIsRefusedWhenApplied() {
        // account.account_type is never updated by the service; raw SQL stands in for a repair script gone wrong
        UUID rule = rule(orgA, "SALES_REVENUE", null, null, milk, null, null, milkRevenue);
        jdbc.update("UPDATE accounting.account SET account_type = 'EXPENSE' WHERE id = ?", milkRevenue);

        assertThatThrownBy(() -> determination.find(orgA, AccountRole.SALES_REVENUE, PostingContext.none().withProductCategory(milk)))
                .hasMessageContaining(rule.toString()).hasMessageContaining("INCOME");
    }
}
