package com.oakebase.accounting;

import com.oakebase.accounting.api.type.AccountRole;
import com.oakebase.accounting.api.type.AccountType;
import com.oakebase.accounting.api.type.NormalBalance;
import com.oakebase.accounting.internal.domain.LedgerAccount;
import com.oakebase.platform.api.error.DomainException;
import com.oakebase.shared.Code;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Aggregate invariants for {@code LedgerAccount}, no database. */
@DisplayName("account aggregate")
class AccountRulesTest {

    private static final UUID ORG = UUID.randomUUID();

    private static LedgerAccount account(AccountType type, NormalBalance normalBalance) {
        return LedgerAccount.create(ORG, Code.of("1000"), "Bank", type, normalBalance, null, true, null);
    }

    @ParameterizedTest
    @CsvSource({"ASSET,DEBIT", "EXPENSE,DEBIT", "LIABILITY,CREDIT", "EQUITY,CREDIT", "INCOME,CREDIT"})
    @DisplayName("normal balance defaults from the account type when not given")
    void normalBalanceDefaultsFromType(AccountType type, NormalBalance expected) {
        assertThat(account(type, null).getNormalBalance()).isEqualTo(expected);
    }

    @Test
    @DisplayName("a contra account keeps the normal balance it was given, opposite its type")
    void contraAccountOverridesTheDefault() {
        LedgerAccount accumDep = LedgerAccount.create(ORG, Code.of("1590"), "Accumulated Depreciation",
                AccountType.ASSET, NormalBalance.CREDIT, null, true, AccountRole.ACCUM_DEPRECIATION);
        assertThat(accumDep.getNormalBalance()).isEqualTo(NormalBalance.CREDIT);

        LedgerAccount drawings = LedgerAccount.create(ORG, Code.of("3300"), "Drawings",
                AccountType.EQUITY, NormalBalance.DEBIT, null, true, AccountRole.DRAWINGS);
        assertThat(drawings.getNormalBalance()).isEqualTo(NormalBalance.DEBIT);
    }

    @Test
    @DisplayName("name is required and trimmed")
    void nameRequired() {
        assertThatThrownBy(() -> LedgerAccount.create(ORG, Code.of("1000"), "  ",
                AccountType.ASSET, null, null, true, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("name");

        LedgerAccount a = LedgerAccount.create(ORG, Code.of("1000"), "  Bank  ",
                AccountType.ASSET, null, null, true, null);
        assertThat(a.getName()).isEqualTo("Bank");
    }

    @Test
    @DisplayName("requires an organization and a type")
    void organizationAndTypeRequired() {
        assertThatThrownBy(() -> LedgerAccount.create(null, Code.of("1000"), "Bank",
                AccountType.ASSET, null, null, true, null))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> LedgerAccount.create(ORG, Code.of("1000"), "Bank",
                null, null, null, true, null))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("update changes name/parent/postable/role but is refused once archived")
    void updateRefusedWhenArchived() {
        LedgerAccount a = account(AccountType.EXPENSE, null);
        UUID parent = UUID.randomUUID();

        a.update("Rent — head office", parent, false, AccountRole.COGS);
        assertThat(a.getName()).isEqualTo("Rent — head office");
        assertThat(a.getParentId()).isEqualTo(parent);
        assertThat(a.isPostable()).isFalse();
        assertThat(a.getRole()).isEqualTo(AccountRole.COGS);

        a.archive();
        assertThatThrownBy(() -> a.update("x", null, true, null))
                .isInstanceOf(DomainException.class)
                .hasMessageContaining("account 1000");
    }

    @Test
    @DisplayName("code is immutable — no setter exposed")
    void codeImmutable() {
        // getMethods() (public, includes inherited), not getDeclaredMethods() — code is declared
        // on LifecycleEntity, not LedgerAccount itself; getDeclaredMethods() never reports
        // inherited members, so it could never fail this assertion regardless of what
        // LifecycleEntity does.
        assertThat(LedgerAccount.class.getMethods())
                .noneMatch(m -> m.getName().equalsIgnoreCase("setCode"));
    }
}
