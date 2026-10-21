package com.oakebase.accounting;

import com.oakebase.accounting.api.type.AccountRole;
import com.oakebase.accounting.api.type.AccountType;
import com.oakebase.accounting.api.type.JournalEntryKind;
import com.oakebase.accounting.api.type.PostingRestriction;
import com.oakebase.accounting.api.type.SourceDocType;
import com.oakebase.accounting.internal.domain.FiscalYear;
import com.oakebase.accounting.internal.domain.JournalEntry;
import com.oakebase.accounting.internal.domain.LedgerAccount;
import com.oakebase.accounting.internal.domain.PostingLine;
import com.oakebase.accounting.internal.error.AccountingError;
import com.oakebase.platform.api.error.DomainException;
import com.oakebase.shared.Code;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Control accounts are system-only (core plan 43, X0): the rule as the aggregate states it, no database. The database
 * copy of the same list is proved against this one in {@code LedgerColumnsIT}.
 */
@DisplayName("control accounts are system-only")
class ControlAccountRulesTest {

    private static final UUID ORG = UUID.randomUUID();
    private static final UUID CUSTOMER = UUID.randomUUID();
    private static final UUID SUPPLIER = UUID.randomUUID();

    private static LedgerAccount account(AccountRole role) {
        return LedgerAccount.create(ORG, Code.of("1000"), "Account", AccountType.ASSET, null, null, true, role);
    }

    @Test
    @DisplayName("exactly receivable, payable, inventory, goods-received-not-invoiced and the two tax accounts are control accounts")
    void theControlRoles() {
        Set<AccountRole> control = EnumSet.noneOf(AccountRole.class);
        for (AccountRole role : AccountRole.values()) {
            if (role.isControl()) {
                control.add(role);
            }
        }
        assertThat(control).containsExactlyInAnyOrder(AccountRole.AR_CONTROL, AccountRole.AP_CONTROL,
                AccountRole.INVENTORY, AccountRole.GRNI, AccountRole.VAT_INPUT, AccountRole.VAT_OUTPUT);
    }

    @ParameterizedTest
    @EnumSource(AccountRole.class)
    @DisplayName("an account takes its restriction from its role at creation")
    void restrictionFollowsTheRole(AccountRole role) {
        assertThat(account(role).getPostingRestriction())
                .isEqualTo(role.isControl() ? PostingRestriction.SYSTEM_ONLY : PostingRestriction.ANY);
    }

    @Test
    @DisplayName("an account with no role is an ordinary account")
    void noRoleIsOrdinary() {
        assertThat(account(null).getPostingRestriction()).isEqualTo(PostingRestriction.ANY);
    }

    @Test
    @DisplayName("giving an ordinary account a control role tightens it")
    void gainingARoleTightens() {
        LedgerAccount account = account(null);

        account.update("Receivables", null, true, AccountRole.AR_CONTROL);

        assertThat(account.getPostingRestriction()).isEqualTo(PostingRestriction.SYSTEM_ONLY);
    }

    @Test
    @DisplayName("taking the role away does not reopen the account - re-mapping must not be a way round the rule")
    void restrictionNeverLoosens() {
        LedgerAccount account = account(AccountRole.AR_CONTROL);

        account.update("Receivables", null, true, null);
        assertThat(account.getPostingRestriction()).isEqualTo(PostingRestriction.SYSTEM_ONLY);

        account.update("Cash", null, true, AccountRole.CASH);
        assertThat(account.getPostingRestriction()).as("changing it to an ordinary role either")
                .isEqualTo(PostingRestriction.SYSTEM_ONLY);
    }

    @Test
    @DisplayName("an ordinary account takes a manual line whatever the tags")
    void ordinaryAccountsAcceptManualLines() {
        LedgerAccount bank = account(AccountRole.BANK);

        assertThatCode(() -> bank.requireManuallyPostable(null, null)).doesNotThrowAnyException();
        assertThatCode(() -> bank.requireManuallyPostable(CUSTOMER, null)).doesNotThrowAnyException();
        assertThat(bank.isAdjustableControl()).isFalse();
    }

    @ParameterizedTest
    @EnumSource(value = AccountRole.class, names = {"INVENTORY", "GRNI", "VAT_INPUT", "VAT_OUTPUT"})
    @DisplayName("inventory, goods-received-not-invoiced and tax accounts are never posted by hand - not even naming a party")
    void neverByHand(AccountRole role) {
        LedgerAccount account = account(role);

        for (UUID[] tags : new UUID[][]{{null, null}, {CUSTOMER, null}, {null, SUPPLIER}}) {
            assertThatThrownBy(() -> account.requireManuallyPostable(tags[0], tags[1]))
                    .isInstanceOf(DomainException.class)
                    .satisfies(e -> assertThat(((DomainException) e).errorCode()).isEqualTo(AccountingError.ACCOUNT_SYSTEM_ONLY));
        }
        assertThat(account.isAdjustableControl()).as("no CONTROL_ADJUST exception").isFalse();
    }

    @Test
    @DisplayName("a receivable takes a manual line only when it names a customer and no supplier")
    void receivableNamesItsCustomer() {
        LedgerAccount receivable = account(AccountRole.AR_CONTROL);

        assertThatCode(() -> receivable.requireManuallyPostable(CUSTOMER, null)).doesNotThrowAnyException();
        assertThat(receivable.isAdjustableControl()).isTrue();
        for (UUID[] tags : new UUID[][]{{null, null}, {null, SUPPLIER}, {CUSTOMER, SUPPLIER}}) {
            assertThatThrownBy(() -> receivable.requireManuallyPostable(tags[0], tags[1]))
                    .satisfies(e -> assertThat(((DomainException) e).errorCode())
                            .isEqualTo(AccountingError.CONTROL_ADJUSTMENT_NEEDS_PARTY));
        }
    }

    @Test
    @DisplayName("a payable takes a manual line only when it names a supplier and no customer")
    void payableNamesItsSupplier() {
        LedgerAccount payable = account(AccountRole.AP_CONTROL);

        assertThatCode(() -> payable.requireManuallyPostable(null, SUPPLIER)).doesNotThrowAnyException();
        assertThat(payable.isAdjustableControl()).isTrue();
        for (UUID[] tags : new UUID[][]{{null, null}, {CUSTOMER, null}, {CUSTOMER, SUPPLIER}}) {
            assertThatThrownBy(() -> payable.requireManuallyPostable(tags[0], tags[1]))
                    .satisfies(e -> assertThat(((DomainException) e).errorCode())
                            .isEqualTo(AccountingError.CONTROL_ADJUSTMENT_NEEDS_PARTY));
        }
    }

    @Test
    @DisplayName("an account that was a control account and lost its role is refused outright, not adjustable")
    void formerControlAccount() {
        LedgerAccount account = account(AccountRole.AR_CONTROL);
        account.update("Receivables", null, true, null);

        assertThat(account.isAdjustableControl()).isFalse();
        assertThatThrownBy(() -> account.requireManuallyPostable(CUSTOMER, null))
                .satisfies(e -> assertThat(((DomainException) e).errorCode()).isEqualTo(AccountingError.ACCOUNT_SYSTEM_ONLY));
    }

    // ---------------------------------------------------------------- the posting engine's half of the rule

    private static final Set<String> STOCK_DOCUMENTS = Set.of(SourceDocType.DELIVERY, SourceDocType.GRN,
            SourceDocType.DIRECT_PURCHASE, SourceDocType.STOCK_ADJUSTMENT, SourceDocType.TRANSIT_LOSS,
            SourceDocType.OPENING_STOCK);

    @Test
    @DisplayName("inventory takes a posting only from a document that moves stock - whoever chose the account")
    void inventoryOnlyFromStockDocuments() {
        LedgerAccount inventory = account(AccountRole.INVENTORY);

        for (String type : new String[]{SourceDocType.DELIVERY, SourceDocType.GRN, SourceDocType.DIRECT_PURCHASE,
                SourceDocType.STOCK_ADJUSTMENT, SourceDocType.TRANSIT_LOSS, SourceDocType.OPENING_STOCK}) {
            assertThatCode(() -> inventory.requirePostableFrom(type)).as(type).doesNotThrowAnyException();
        }
        for (String type : new String[]{"MANUAL", SourceDocType.OPENING_BALANCE, SourceDocType.SUPPLIER_INVOICE,
                SourceDocType.SALES_INVOICE, SourceDocType.PAYMENT, SourceDocType.RECEIPT}) {
            assertThatThrownBy(() -> inventory.requirePostableFrom(type)).as(type)
                    .satisfies(e -> assertThat(((DomainException) e).errorCode()).isEqualTo(AccountingError.ACCOUNT_SYSTEM_ONLY));
        }
    }

    @Test
    @DisplayName("the list of documents that move stock is exactly the six, and nothing else claims to")
    void stockDocumentsAreExactlyTheSix() {
        for (String type : STOCK_DOCUMENTS) {
            assertThat(SourceDocType.movesStock(type)).as(type).isTrue();
        }
        for (String type : new String[]{"MANUAL", SourceDocType.OPENING_BALANCE, SourceDocType.SUPPLIER_INVOICE,
                SourceDocType.SALES_INVOICE, SourceDocType.PAYMENT, SourceDocType.RECEIPT, SourceDocType.REVERSAL, null}) {
            assertThat(SourceDocType.movesStock(type)).as(String.valueOf(type)).isFalse();
        }
    }

    @Test
    @DisplayName("ordinary accounts, and control accounts of other roles, are not restricted by source type here")
    void otherAccountsTakeAnySource() {
        for (AccountRole role : new AccountRole[]{AccountRole.BANK, AccountRole.AR_CONTROL, AccountRole.AP_CONTROL,
                AccountRole.GRNI, AccountRole.VAT_INPUT, AccountRole.VAT_OUTPUT}) {
            assertThatCode(() -> account(role).requirePostableFrom(SourceDocType.SALES_INVOICE)).as(role.name())
                    .doesNotThrowAnyException();
        }
        assertThatCode(() -> account(null).requirePostableFrom("MANUAL")).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("a control account that lost its role has no owner left: nothing posts to it, an ordinary new role posts as that role")
    void formerControlAccountsOrphan() {
        LedgerAccount orphan = account(AccountRole.VAT_OUTPUT);
        orphan.update("Tax", null, true, null);
        assertThatThrownBy(() -> orphan.requirePostableFrom(SourceDocType.SALES_INVOICE))
                .satisfies(e -> assertThat(((DomainException) e).errorCode()).isEqualTo(AccountingError.ACCOUNT_SYSTEM_ONLY));

        LedgerAccount repurposed = account(AccountRole.VAT_OUTPUT);
        repurposed.update("Cash", null, true, AccountRole.CASH);
        assertThatCode(() -> repurposed.requirePostableFrom(SourceDocType.RECEIPT)).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("the journal entry applies the rule: a supplier invoice cannot debit inventory (a tax code can name any account id), a goods receipt can")
    void entryRefusesInventoryFromTheWrongDocument() {
        FiscalYear year = FiscalYear.open(ORG, LocalDate.of(2026, 7, 1));
        LedgerAccount inventory = account(AccountRole.INVENTORY);
        LedgerAccount payable = account(AccountRole.AP_CONTROL);
        List<PostingLine> lines = List.of(
                new PostingLine(inventory, new BigDecimal("100"), null, null, null, null, null, null, null, null),
                new PostingLine(payable, null, new BigDecimal("100"), null, SUPPLIER, null, null, null, null, null));
        Instant when = Instant.parse("2026-09-10T10:00:00Z");

        assertThatThrownBy(() -> JournalEntry.post(ORG, year.getPeriods().get(2), when, SourceDocType.SUPPLIER_INVOICE,
                null, "m", "JE-1", UUID.randomUUID(), lines))
                .satisfies(e -> assertThat(((DomainException) e).errorCode()).isEqualTo(AccountingError.ACCOUNT_SYSTEM_ONLY));
        assertThat(JournalEntry.post(ORG, year.getPeriods().get(2), when, SourceDocType.GRN, null, "m", "JE-2",
                UUID.randomUUID(), lines).getLines()).hasSize(2);
    }

    @Test
    @DisplayName("an entry is OPENING when it loads an opening position, NORMAL otherwise")
    void entryKindFollowsTheSourceType() {
        assertThat(JournalEntryKind.of(SourceDocType.OPENING_BALANCE)).isEqualTo(JournalEntryKind.OPENING);
        assertThat(JournalEntryKind.of(SourceDocType.OPENING_STOCK)).isEqualTo(JournalEntryKind.OPENING);
        for (String type : new String[]{"MANUAL", SourceDocType.SALES_INVOICE, SourceDocType.GRN, SourceDocType.REVERSAL,
                SourceDocType.STOCK_ADJUSTMENT}) {
            assertThat(JournalEntryKind.of(type)).as(type).isEqualTo(JournalEntryKind.NORMAL);
        }
    }
}
