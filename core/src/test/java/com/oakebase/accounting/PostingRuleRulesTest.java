package com.oakebase.accounting;

import com.oakebase.accounting.api.type.AccountRole;
import com.oakebase.accounting.api.type.AccountType;
import com.oakebase.accounting.api.type.PostingContext;
import com.oakebase.accounting.internal.domain.LedgerAccount;
import com.oakebase.accounting.internal.domain.PostingRule;
import com.oakebase.accounting.internal.domain.StandardChart;
import com.oakebase.accounting.internal.error.AccountingError;
import com.oakebase.platform.api.error.CommonError;
import com.oakebase.platform.api.error.DomainException;
import com.oakebase.platform.api.error.ErrorCode;
import com.oakebase.shared.Code;
import com.oakebase.shared.LifecycleStatus;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The posting rule aggregate and the vocabulary around it (core plan 43, X1), no database: what a rule may be, what an
 * account must be to take one, and that the role-to-type table agrees with the standard chart.
 */
@DisplayName("posting rule aggregate")
class PostingRuleRulesTest {

    private static final UUID ORG = UUID.randomUUID();
    private static final UUID SHOP = UUID.randomUUID();

    private static LedgerAccount account(AccountType type, AccountRole role) {
        LedgerAccount account = LedgerAccount.create(ORG, Code.of("4" + Math.abs(UUID.randomUUID().hashCode() % 900 + 100)),
                "Account", type, null, null, true, role);
        ReflectionTestUtils.setField(account, "id", UUID.randomUUID());
        return account;
    }

    private static void refusedWith(Runnable action, ErrorCode expected) {
        assertThatThrownBy(action::run).isInstanceOfSatisfying(DomainException.class,
                e -> assertThat(e.errorCode()).isEqualTo(expected));
    }

    // ---------------------------------------------------------------- the vocabulary

    @Test
    @DisplayName("every role's expected type is the type the standard chart gives it - a new role cannot disagree")
    void expectedTypesMatchTheStandardChart() {
        for (StandardChart.Line line : StandardChart.LINES) {
            if (line.role() != null) {
                assertThat(line.role().expectedType()).as(line.role().name()).isEqualTo(line.type());
            }
        }
    }

    @Test
    @DisplayName("conditions are normalised: codes are trimmed and upper case, blank means none, and only named fields count")
    void contextNormalises() {
        PostingContext context = new PostingContext(SHOP, null, null, "  cash ", "  ");

        assertThat(context.paymentMethod()).isEqualTo("CASH");
        assertThat(context.reasonCode()).isNull();
        assertThat(context.asConditions()).containsOnlyKeys("location", "payment");
        assertThat(context.isEmpty()).isFalse();
        assertThat(PostingContext.none().isEmpty()).isTrue();
        assertThat(PostingContext.PRECEDENCE).containsExactly("location", "orgUnit", "category", "payment", "reason");
        assertThat(new PostingContext(SHOP, UUID.randomUUID(), UUID.randomUUID(), "CASH", "RECOUNT").asConditions().keySet())
                .containsExactlyElementsOf(PostingContext.PRECEDENCE);
    }

    // ---------------------------------------------------------------- creating a rule

    @Test
    @DisplayName("a rule keeps its role, organization, conditions and account, with the conditions normalised")
    void createsARule() {
        LedgerAccount till = account(AccountType.ASSET, null);

        PostingRule rule = PostingRule.create(ORG, AccountRole.CASH, new PostingContext(SHOP, null, null, "cash", null), till);

        assertThat(rule.getOrganizationId()).isEqualTo(ORG);
        assertThat(rule.getRole()).isEqualTo(AccountRole.CASH);
        assertThat(rule.getAccountId()).isEqualTo(till.getId());
        assertThat(rule.getStatus()).isEqualTo(LifecycleStatus.ACTIVE);
        assertThat(rule.conditions()).isEqualTo(new PostingContext(SHOP, null, null, "CASH", null));
    }

    @ParameterizedTest
    @EnumSource(AccountRole.class)
    @DisplayName("control roles take no rules; every other role does")
    void controlRolesTakeNoRules(AccountRole role) {
        LedgerAccount destination = account(role.expectedType(), null);
        Runnable create = () -> PostingRule.create(ORG, role, PostingContext.at(SHOP), destination);

        if (role.isControl()) {
            refusedWith(create, AccountingError.POSTING_RULE_ROLE_NOT_RULEABLE);
        } else {
            assertThatCode(create::run).doesNotThrowAnyException();
        }
    }

    @Test
    @DisplayName("every role's usable conditions are real parts of the situation, and the wired roles are exactly what their posting sites supply")
    void roleConditions() {
        for (AccountRole role : AccountRole.values()) {
            assertThat(PostingContext.PRECEDENCE).as(role.name()).containsAll(role.ruleConditions());
        }
        assertThat(AccountRole.SALES_REVENUE.ruleConditions()).containsExactlyInAnyOrder("location", "orgUnit", "category");
        assertThat(AccountRole.COGS.ruleConditions()).containsExactlyInAnyOrder("location", "orgUnit", "category");
        assertThat(AccountRole.CASH.ruleConditions()).containsExactlyInAnyOrder("location", "orgUnit", "payment");
        assertThat(AccountRole.BANK.ruleConditions()).containsExactlyInAnyOrder("location", "orgUnit", "payment");
        assertThat(AccountRole.INVENTORY_LOSS.ruleConditions()).containsExactlyInAnyOrder("location", "orgUnit", "category", "reason");
    }

    @Test
    @DisplayName("a rule naming a condition its postings never ask about is refused - it would be stored and never apply (audit finding)")
    void conditionsMustBeApplicable() {
        LedgerAccount revenue = account(AccountType.INCOME, null);
        LedgerAccount till = account(AccountType.ASSET, null);
        UUID category = UUID.randomUUID();

        refusedWith(() -> PostingRule.create(ORG, AccountRole.SALES_REVENUE, new PostingContext(null, null, null, "CASH", null), revenue),
                AccountingError.POSTING_RULE_CONDITION_NOT_APPLICABLE);
        refusedWith(() -> PostingRule.create(ORG, AccountRole.SALES_REVENUE, new PostingContext(SHOP, null, category, null, "THEFT"), revenue),
                AccountingError.POSTING_RULE_CONDITION_NOT_APPLICABLE);
        refusedWith(() -> PostingRule.create(ORG, AccountRole.CASH, new PostingContext(null, null, category, null, null), till),
                AccountingError.POSTING_RULE_CONDITION_NOT_APPLICABLE);
        assertThatThrownBy(() -> PostingRule.create(ORG, AccountRole.SALES_REVENUE, new PostingContext(null, null, null, "CASH", null), revenue))
                .hasMessageContaining("payment").hasMessageContaining("category, location, orgUnit");
        assertThatCode(() -> PostingRule.create(ORG, AccountRole.SALES_REVENUE, new PostingContext(SHOP, null, category, null, null), revenue))
                .doesNotThrowAnyException();
        assertThatCode(() -> PostingRule.create(ORG, AccountRole.CASH, new PostingContext(SHOP, null, null, "CASH", null), till))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("a rule must name at least one condition - with none it would be the default")
    void needsACondition() {
        refusedWith(() -> PostingRule.create(ORG, AccountRole.SALES_REVENUE, PostingContext.none(),
                account(AccountType.INCOME, null)), AccountingError.POSTING_RULE_NEEDS_CONDITION);
        refusedWith(() -> PostingRule.create(ORG, AccountRole.SALES_REVENUE, new PostingContext(null, null, null, " ", ""),
                account(AccountType.INCOME, null)), AccountingError.POSTING_RULE_NEEDS_CONDITION);
    }

    // ---------------------------------------------------------------- what an account must be

    @Test
    @DisplayName("an account takes a rule only if it is of the role's type, active, postable, in the organization and not system-only")
    void suitability() {
        PostingContext when = PostingContext.at(SHOP);
        AccountRole role = AccountRole.SALES_REVENUE;

        refusedWith(() -> PostingRule.create(ORG, role, when, account(AccountType.ASSET, null)),
                AccountingError.POSTING_RULE_ACCOUNT_UNSUITABLE);
        refusedWith(() -> PostingRule.create(ORG, role, when, account(AccountType.EXPENSE, null)),
                AccountingError.POSTING_RULE_ACCOUNT_UNSUITABLE);

        LedgerAccount archived = account(AccountType.INCOME, null);
        archived.archive();
        refusedWith(() -> PostingRule.create(ORG, role, when, archived), AccountingError.POSTING_RULE_ACCOUNT_UNSUITABLE);

        LedgerAccount heading = LedgerAccount.create(ORG, Code.of("4000"), "Income", AccountType.INCOME, null, null, false, null);
        ReflectionTestUtils.setField(heading, "id", UUID.randomUUID());
        refusedWith(() -> PostingRule.create(ORG, role, when, heading), AccountingError.POSTING_RULE_ACCOUNT_UNSUITABLE);

        LedgerAccount foreign = LedgerAccount.create(UUID.randomUUID(), Code.of("4100"), "Other", AccountType.INCOME, null, null, true, null);
        ReflectionTestUtils.setField(foreign, "id", UUID.randomUUID());
        refusedWith(() -> PostingRule.create(ORG, role, when, foreign), AccountingError.POSTING_RULE_ACCOUNT_UNSUITABLE);

        assertThatCode(() -> PostingRule.create(ORG, role, when, account(AccountType.INCOME, null))).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("an account that was a control account stays system-only and cannot take a rule, whatever role it has now")
    void formerControlAccountIsRefused() {
        LedgerAccount cash = account(AccountType.ASSET, AccountRole.AR_CONTROL);
        cash.update("Cash", null, true, AccountRole.CASH);

        assertThat(AccountRole.CASH.expectedType()).isEqualTo(AccountType.ASSET);
        refusedWith(() -> PostingRule.create(ORG, AccountRole.BANK, PostingContext.at(SHOP), cash),
                AccountingError.POSTING_RULE_ACCOUNT_UNSUITABLE);
        assertThat(PostingRule.unsuitability(ORG, AccountRole.BANK, cash)).contains("system-only");
    }

    @Test
    @DisplayName("the refusal names the account and what is wrong, and unsuitability is null for a good account")
    void unsuitabilityIsExplained() {
        LedgerAccount bank = account(AccountType.ASSET, null);

        assertThat(PostingRule.unsuitability(ORG, AccountRole.SALES_REVENUE, bank))
                .contains("SALES_REVENUE").contains("INCOME").contains("ASSET");
        assertThat(PostingRule.unsuitability(ORG, AccountRole.CASH, bank)).isNull();
        assertThatThrownBy(() -> PostingRule.requireSuitable(ORG, AccountRole.SALES_REVENUE, bank))
                .hasMessageContaining(bank.getCode().value());
    }

    // ---------------------------------------------------------------- changing a rule

    @Test
    @DisplayName("only the account changes, and the new one must be as suitable as the first")
    void changeAccount() {
        LedgerAccount first = account(AccountType.INCOME, null);
        LedgerAccount second = account(AccountType.INCOME, null);
        PostingRule rule = PostingRule.create(ORG, AccountRole.SALES_REVENUE, PostingContext.at(SHOP), first);

        rule.changeAccount(second);
        assertThat(rule.getAccountId()).isEqualTo(second.getId());
        refusedWith(() -> rule.changeAccount(account(AccountType.EXPENSE, null)), AccountingError.POSTING_RULE_ACCOUNT_UNSUITABLE);
        assertThat(rule.getAccountId()).as("a refused change leaves it as it was").isEqualTo(second.getId());
    }

    @Test
    @DisplayName("an archived rule cannot be repointed or archived again; an active one cannot be activated again")
    void lifecycle() {
        PostingRule rule = PostingRule.create(ORG, AccountRole.SALES_REVENUE, PostingContext.at(SHOP), account(AccountType.INCOME, null));

        refusedWith(rule::activate, CommonError.ALREADY_ACTIVE);
        rule.archive();
        assertThat(rule.isActive()).isFalse();
        refusedWith(rule::archive, CommonError.ALREADY_ARCHIVED);
        refusedWith(() -> rule.changeAccount(account(AccountType.INCOME, null)), CommonError.ARCHIVED);
        rule.activate();
        assertThat(rule.isActive()).isTrue();
    }
}
