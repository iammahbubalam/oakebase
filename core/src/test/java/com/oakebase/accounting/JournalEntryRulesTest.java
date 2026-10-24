package com.oakebase.accounting;

import com.oakebase.accounting.api.type.AccountType;
import com.oakebase.accounting.internal.domain.FiscalPeriod;
import com.oakebase.accounting.internal.domain.FiscalYear;
import com.oakebase.accounting.internal.domain.JournalEntry;
import com.oakebase.accounting.internal.domain.LedgerAccount;
import com.oakebase.accounting.internal.domain.PostingLine;
import com.oakebase.accounting.internal.error.AccountingError;
import com.oakebase.platform.api.error.DomainException;
import com.oakebase.shared.Code;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Aggregate invariants for {@code JournalEntry}, no database. */
@DisplayName("journal entry aggregate")
class JournalEntryRulesTest {

    private static final UUID ORG = UUID.randomUUID();
    private static final UUID OTHER_ORG = UUID.randomUUID();
    private static final UUID ACTOR = UUID.randomUUID();
    private static final UUID SHOP = UUID.randomUUID();
    private static final UUID UNIT = UUID.randomUUID();
    private static final Instant WHEN = Instant.parse("2026-09-10T10:00:00Z");

    private static FiscalPeriod openPeriod() {
        return FiscalYear.open(ORG, LocalDate.of(2026, 7, 1)).getPeriods().get(2);
    }

    private static LedgerAccount account(String code) {
        return LedgerAccount.create(ORG, Code.of(code), "Acc " + code, AccountType.ASSET, null,
                null, true, null);
    }

    private static PostingLine line(LedgerAccount account, String debit, String credit) {
        return new PostingLine(account, bd(debit), bd(credit), null, null, null, null, null, null, null);
    }

    private static BigDecimal bd(String v) {
        return v == null ? null : new BigDecimal(v);
    }

    private static JournalEntry post(List<PostingLine> lines) {
        return JournalEntry.post(ORG, openPeriod(), WHEN, "MANUAL", null, "memo", "JE-1",
                ACTOR, lines);
    }

    @Test
    @DisplayName("a balanced two-line entry posts, lines numbered from 1, amounts at scale 4")
    void balancedEntryPosts() {
        JournalEntry entry = post(List.of(
                line(account("1000"), "100.123456", null),
                line(account("4000"), null, "100.123456")));

        assertThat(entry.getEntryNo()).isEqualTo("JE-1");
        assertThat(entry.getLines()).hasSize(2);
        assertThat(entry.getLines().get(0).getLineNo()).isEqualTo((short) 1);
        assertThat(entry.getLines().get(1).getLineNo()).isEqualTo((short) 2);
        assertThat(entry.getLines().get(0).getDebit()).isEqualByComparingTo("100.1235");
        assertThat(entry.getLines().get(0).getDebit().scale()).isEqualTo(4);
        assertThat(entry.getLines().get(0).getCurrencyCode()).isEqualTo("BDT");
    }

    @Test
    @DisplayName("Σ debits must equal Σ credits")
    void unbalancedRejected() {
        assertThatThrownBy(() -> post(List.of(
                line(account("1000"), "100", null),
                line(account("4000"), null, "90"))))
                .isInstanceOf(DomainException.class)
                .extracting(e -> ((DomainException) e).errorCode())
                .isEqualTo(AccountingError.JOURNAL_NOT_BALANCED);
    }

    @Test
    @DisplayName("an entry needs at least two lines")
    void tooFewLines() {
        assertThatThrownBy(() -> post(List.of(line(account("1000"), "100", null))))
                .isInstanceOf(DomainException.class)
                .extracting(e -> ((DomainException) e).errorCode())
                .isEqualTo(AccountingError.JOURNAL_TOO_FEW_LINES);
    }

    @Test
    @DisplayName("a line carries a debit or a credit — not both, not neither")
    void debitXorCredit() {
        assertThatThrownBy(() -> post(List.of(
                line(account("1000"), "100", "100"),
                line(account("4000"), null, "100"))))
                .extracting(e -> ((DomainException) e).errorCode())
                .isEqualTo(AccountingError.JOURNAL_LINE_DEBIT_XOR_CREDIT);

        assertThatThrownBy(() -> post(List.of(
                line(account("1000"), "0", "0"),
                line(account("4000"), null, "100"))))
                .extracting(e -> ((DomainException) e).errorCode())
                .isEqualTo(AccountingError.JOURNAL_LINE_DEBIT_XOR_CREDIT);
    }

    @Test
    @DisplayName("a line may not be tagged with both a customer and a supplier")
    void partnerAmbiguous() {
        PostingLine both = new PostingLine(account("1200"), bd("100"), null,
                UUID.randomUUID(), UUID.randomUUID(), null, null, null, null, null);
        assertThatThrownBy(() -> post(List.of(both, line(account("4000"), null, "100"))))
                .extracting(e -> ((DomainException) e).errorCode())
                .isEqualTo(AccountingError.JOURNAL_LINE_PARTNER_AMBIGUOUS);
    }

    @Test
    @DisplayName("every line's account belongs to the entry's organization")
    void accountOrganizationMismatch() {
        LedgerAccount foreign = LedgerAccount.create(OTHER_ORG, Code.of("1000"), "Foreign",
                AccountType.ASSET, null, null, true, null);
        assertThatThrownBy(() -> post(List.of(
                line(foreign, "100", null),
                line(account("4000"), null, "100"))))
                .extracting(e -> ((DomainException) e).errorCode())
                .isEqualTo(AccountingError.ACCOUNT_ORGANIZATION_MISMATCH);
    }

    @Test
    @DisplayName("only postable, active accounts receive lines")
    void accountNotPostable() {
        LedgerAccount heading = LedgerAccount.create(ORG, Code.of("1"), "Assets", AccountType.ASSET,
                null, null, false, null);
        assertThatThrownBy(() -> post(List.of(
                line(heading, "100", null),
                line(account("4000"), null, "100"))))
                .extracting(e -> ((DomainException) e).errorCode())
                .isEqualTo(AccountingError.ACCOUNT_NOT_POSTABLE);

        LedgerAccount archived = account("1000");
        archived.archive();
        assertThatThrownBy(() -> post(List.of(
                line(archived, "100", null),
                line(account("4000"), null, "100"))))
                .extracting(e -> ((DomainException) e).errorCode())
                .isEqualTo(AccountingError.ACCOUNT_NOT_POSTABLE);
    }

    @Test
    @DisplayName("posting into a closed period is refused by the aggregate")
    void closedPeriodRejected() {
        FiscalPeriod period = openPeriod();
        period.close(ACTOR);
        assertThatThrownBy(() -> JournalEntry.post(ORG, period, WHEN, "MANUAL", null, "memo",
                "JE-1", ACTOR, List.of(
                        line(account("1000"), "100", null),
                        line(account("4000"), null, "100"))))
                .extracting(e -> ((DomainException) e).errorCode())
                .isEqualTo(AccountingError.PERIOD_CLOSED);
    }

    @Test
    @DisplayName("reverse mirrors every line and points at the original")
    void reverseSwapsLines() {
        JournalEntry original = post(List.of(
                new PostingLine(account("1200"), bd("115"), null, UUID.randomUUID(), null,
                        null, SHOP, UNIT, Map.of("fund", "grant-2026"), "AR"),
                line(account("4000"), null, "100"),
                line(account("2100"), null, "15")));

        JournalEntry reversal = original.reverse(openPeriod(),
                Instant.parse("2026-09-10T11:00:00Z"), "JE-2", ACTOR);

        // reversalOfId is the persisted id, so it is asserted in AccountingPostingIT, not here.
        assertThat(reversal.getSourceDocType()).isEqualTo("REVERSAL");
        assertThat(reversal.getMemo()).isEqualTo("Reversal of JE-1");
        assertThat(reversal.getLines()).hasSize(3);
        assertThat(reversal.getLines().get(0).getCredit()).isEqualByComparingTo("115");
        assertThat(reversal.getLines().get(0).getDebit()).isEqualByComparingTo("0");
        assertThat(reversal.getLines().get(0).getCustomerId())
                .isEqualTo(original.getLines().get(0).getCustomerId());
        assertThat(reversal.getLines().get(0).getDimensions()).containsEntry("fund", "grant-2026");
        // Where and who are stamped on the line and the mirror keeps them: profit by shop must net to zero
        // for a reversed sale, not leave the original sitting in the shop's column alone (rule 19).
        assertThat(reversal.getLines().get(0).getLocationId()).isEqualTo(SHOP);
        assertThat(reversal.getLines().get(0).getOrgUnitId()).isEqualTo(UNIT);
        assertThat(reversal.getLines().get(1).getLocationId()).as("an untagged line stays untagged").isNull();
    }

    @Test
    @DisplayName("a line keeps the posting rule that chose its account, and the reversal's mirror keeps it too (core plan 43, X1c)")
    void ruleStampSurvivesReversal() {
        UUID rule = UUID.randomUUID();
        JournalEntry original = post(List.of(
                new PostingLine(account("5210"), bd("40"), null, null, null, null, null, null, null, "Loss", rule),
                line(account("1300"), null, "40")));

        JournalEntry reversal = original.reverse(openPeriod(), Instant.parse("2026-09-10T11:00:00Z"), "JE-2", ACTOR);

        assertThat(original.getLines().get(0).getDeterminationRuleId()).isEqualTo(rule);
        assertThat(original.getLines().get(1).getDeterminationRuleId()).as("no rule chose the other account").isNull();
        assertThat(reversal.getLines().get(0).getDeterminationRuleId()).isEqualTo(rule);
        assertThat(reversal.getLines().get(1).getDeterminationRuleId()).isNull();
    }

    @Test
    @DisplayName("a reversal cannot itself be reversed")
    void cannotReverseAReversal() {
        JournalEntry original = post(List.of(
                line(account("1000"), "100", null),
                line(account("4000"), null, "100")));
        JournalEntry reversal = original.reverse(openPeriod(), WHEN, "JE-2", ACTOR);

        assertThatThrownBy(() -> reversal.reverse(openPeriod(), WHEN, "JE-3", ACTOR))
                .extracting(e -> ((DomainException) e).errorCode())
                .isEqualTo(AccountingError.CANNOT_REVERSE_A_REVERSAL);
    }

    @Test
    @DisplayName("a reversal into a closed period is refused, exactly like an ordinary post")
    void reverseIntoClosedPeriodRejected() {
        JournalEntry original = post(List.of(
                line(account("1000"), "100", null),
                line(account("4000"), null, "100")));

        FiscalPeriod closed = openPeriod();
        closed.close(ACTOR);

        assertThatThrownBy(() -> original.reverse(closed, WHEN, "JE-2", ACTOR))
                .extracting(e -> ((DomainException) e).errorCode())
                .isEqualTo(AccountingError.PERIOD_CLOSED);
    }

    @Test
    @DisplayName("a receivable or payable line can fall due on a day; the day is kept on the line, and a reversal's mirror carries none")
    void dueDateOnAPartyLine() {
        LocalDate due = LocalDate.of(2026, 10, 10);
        UUID customer = UUID.randomUUID();
        PostingLine receivable = new PostingLine(account("1200"), bd("100"), null, customer, null, null, null, null, null, null,
                null, due);

        JournalEntry entry = post(List.of(receivable, line(account("4000"), null, "100")));

        assertThat(entry.getLines().get(0).getDueOn()).isEqualTo(due);
        assertThat(entry.getLines().get(1).getDueOn()).isNull();
        JournalEntry mirror = entry.reverse(openPeriod(), WHEN, "JE-2", ACTOR);
        assertThat(mirror.getLines()).extracting(line -> line.getDueOn()).containsOnlyNulls();
    }

    @Test
    @DisplayName("a due date on a line that names no customer or supplier is refused")
    void dueDateNeedsAParty() {
        PostingLine plain = new PostingLine(account("1000"), bd("100"), null, null, null, null, null, null, null, null,
                null, LocalDate.of(2026, 10, 10));

        assertThatThrownBy(() -> post(List.of(plain, line(account("4000"), null, "100"))))
                .extracting(e -> ((DomainException) e).errorCode())
                .isEqualTo(AccountingError.JOURNAL_LINE_DUE_NEEDS_PARTY);
    }
}
