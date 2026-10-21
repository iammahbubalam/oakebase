package com.oakebase.accounting;

import com.oakebase.accounting.api.type.PartyType;
import com.oakebase.accounting.internal.domain.Allocation;
import com.oakebase.accounting.internal.domain.OpenItem;
import com.oakebase.accounting.internal.error.AccountingError;
import com.oakebase.platform.api.error.DomainException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** What may be matched with what (core plan 43, X3), no database: the aggregate's rules and the open item's. */
@DisplayName("allocation aggregate")
class AllocationRulesTest {

    private static final UUID ORG = UUID.randomUUID();
    private static final UUID ACCOUNT = UUID.randomUUID();
    private static final UUID CUSTOMER = UUID.randomUUID();
    private static final UUID ACTOR = UUID.randomUUID();

    private static OpenItem item(boolean debit, String amount, String open) {
        return new OpenItem(UUID.randomUUID(), UUID.randomUUID(), ORG, ACCOUNT, PartyType.CUSTOMER, CUSTOMER, debit,
                new BigDecimal(amount), new BigDecimal(open));
    }

    private static void refusedWith(Runnable action, AccountingError expected) {
        assertThatThrownBy(action::run).isInstanceOfSatisfying(DomainException.class,
                e -> assertThat(e.errorCode()).isEqualTo(expected));
    }

    // ---------------------------------------------------------------- the open item

    @Test
    @DisplayName("an open item has between nothing and the whole line open; matching reduces it")
    void openItemBounds() {
        OpenItem invoice = item(true, "1000", "1000");

        assertThat(invoice.after(new BigDecimal("400")).open()).isEqualByComparingTo("600");
        assertThat(invoice.after(new BigDecimal("1000")).open()).isEqualByComparingTo("0");
        assertThatThrownBy(() -> item(true, "1000", "1001")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> item(true, "1000", "-1")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> invoice.after(new BigDecimal("1001"))).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("a customer's bill is a debit, a supplier's is a credit, and each kind of party has its own control role")
    void partyTypes() {
        assertThat(PartyType.CUSTOMER.billIsDebit()).isTrue();
        assertThat(PartyType.SUPPLIER.billIsDebit()).isFalse();
        assertThat(PartyType.CUSTOMER.controlRole().name()).isEqualTo("AR_CONTROL");
        assertThat(PartyType.SUPPLIER.controlRole().name()).isEqualTo("AP_CONTROL");
    }

    // ---------------------------------------------------------------- matching

    @Test
    @DisplayName("a debit item and a credit item of one party on one account match for an amount up to what both have open")
    void validMatch() {
        OpenItem invoice = item(true, "1000", "1000");
        OpenItem receipt = item(false, "400", "400");

        Allocation allocation = Allocation.apply(invoice, receipt, new BigDecimal("400"), ACTOR);

        assertThat(allocation.getKind()).isEqualTo(Allocation.Kind.APPLY);
        assertThat(allocation.getOrganizationId()).isEqualTo(ORG);
        assertThat(allocation.getPartyType()).isEqualTo(PartyType.CUSTOMER);
        assertThat(allocation.getPartyId()).isEqualTo(CUSTOMER);
        assertThat(allocation.getControlAccountId()).isEqualTo(ACCOUNT);
        assertThat(allocation.getDebitLineId()).isEqualTo(invoice.lineId());
        assertThat(allocation.getCreditLineId()).isEqualTo(receipt.lineId());
        assertThat(allocation.getAmount()).isEqualByComparingTo("400");
        assertThat(allocation.getAllocatedBy()).isEqualTo(ACTOR);
        assertThat(allocation.getUnapplyOfId()).isNull();
        assertThat(allocation.getAllocatedAt()).as("set only when persisted").isNull();
    }

    @Test
    @DisplayName("exactly what is open on the smaller item is allowed; a cent more is not, whichever item is the smaller")
    void amountBounds() {
        OpenItem invoice = item(true, "1000", "600");
        OpenItem receipt = item(false, "500", "500");

        assertThatCode(() -> Allocation.apply(invoice, receipt, new BigDecimal("500"), ACTOR)).doesNotThrowAnyException();
        refusedWith(() -> Allocation.apply(invoice, receipt, new BigDecimal("500.0001"), ACTOR), AccountingError.ALLOCATION_EXCEEDS_OPEN);
        refusedWith(() -> Allocation.apply(invoice, item(false, "900", "900"), new BigDecimal("600.0001"), ACTOR),
                AccountingError.ALLOCATION_EXCEEDS_OPEN);
        refusedWith(() -> Allocation.apply(item(true, "1000", "0"), receipt, new BigDecimal("1"), ACTOR),
                AccountingError.ALLOCATION_EXCEEDS_OPEN);
    }

    @Test
    @DisplayName("the amount must be positive, one item cannot be matched with itself, and two debits or two credits are not a match")
    void shapeRules() {
        OpenItem invoice = item(true, "1000", "1000");
        OpenItem receipt = item(false, "1000", "1000");

        assertThatThrownBy(() -> Allocation.apply(invoice, receipt, BigDecimal.ZERO, ACTOR)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Allocation.apply(invoice, receipt, new BigDecimal("-1"), ACTOR)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Allocation.apply(invoice, receipt, null, ACTOR)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Allocation.apply(invoice, item(true, "5", "5"), BigDecimal.ONE, ACTOR))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Allocation.apply(item(false, "5", "5"), receipt, BigDecimal.ONE, ACTOR))
                .isInstanceOf(IllegalArgumentException.class);
        OpenItem same = new OpenItem(invoice.lineId(), UUID.randomUUID(), ORG, ACCOUNT, PartyType.CUSTOMER, CUSTOMER, false,
                new BigDecimal("5"), new BigDecimal("5"));
        assertThatThrownBy(() -> Allocation.apply(invoice, same, BigDecimal.ONE, ACTOR)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("items of different parties, of different kinds of party, or of different organizations never match")
    void partyRules() {
        OpenItem invoice = item(true, "1000", "1000");
        OpenItem otherCustomer = new OpenItem(UUID.randomUUID(), UUID.randomUUID(), ORG, ACCOUNT, PartyType.CUSTOMER,
                UUID.randomUUID(), false, new BigDecimal("500"), new BigDecimal("500"));
        OpenItem supplierSide = new OpenItem(UUID.randomUUID(), UUID.randomUUID(), ORG, ACCOUNT, PartyType.SUPPLIER, CUSTOMER,
                false, new BigDecimal("500"), new BigDecimal("500"));
        OpenItem otherOrganization = new OpenItem(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), ACCOUNT,
                PartyType.CUSTOMER, CUSTOMER, false, new BigDecimal("500"), new BigDecimal("500"));

        refusedWith(() -> Allocation.apply(invoice, otherCustomer, BigDecimal.ONE, ACTOR), AccountingError.ALLOCATION_PARTY_MISMATCH);
        refusedWith(() -> Allocation.apply(invoice, supplierSide, BigDecimal.ONE, ACTOR), AccountingError.ALLOCATION_PARTY_MISMATCH);
        refusedWith(() -> Allocation.apply(invoice, otherOrganization, BigDecimal.ONE, ACTOR), AccountingError.ALLOCATION_PARTY_MISMATCH);
    }

    @Test
    @DisplayName("items on different control accounts never match")
    void accountRules() {
        OpenItem invoice = item(true, "1000", "1000");
        OpenItem elsewhere = new OpenItem(UUID.randomUUID(), UUID.randomUUID(), ORG, UUID.randomUUID(), PartyType.CUSTOMER,
                CUSTOMER, false, new BigDecimal("500"), new BigDecimal("500"));

        refusedWith(() -> Allocation.apply(invoice, elsewhere, BigDecimal.ONE, ACTOR), AccountingError.ALLOCATION_ACCOUNT_MISMATCH);
    }

    // ---------------------------------------------------------------- undoing

    private static Allocation saved(Allocation allocation) {
        org.springframework.test.util.ReflectionTestUtils.setField(allocation, "id", UUID.randomUUID());
        return allocation;
    }

    @Test
    @DisplayName("an undo repeats the match in full - lines, party, account, amount - and says which match it undoes")
    void undoRepeatsTheMatch() {
        Allocation match = saved(Allocation.apply(item(true, "1000", "1000"), item(false, "400", "400"), new BigDecimal("250"), ACTOR));
        UUID undoer = UUID.randomUUID();

        Allocation undo = Allocation.unapply(match, undoer);

        assertThat(undo.getKind()).isEqualTo(Allocation.Kind.UNAPPLY);
        assertThat(undo.getUnapplyOfId()).isEqualTo(match.getId());
        assertThat(undo.getDebitLineId()).isEqualTo(match.getDebitLineId());
        assertThat(undo.getCreditLineId()).isEqualTo(match.getCreditLineId());
        assertThat(undo.getAmount()).isEqualByComparingTo("250");
        assertThat(undo.getOrganizationId()).isEqualTo(match.getOrganizationId());
        assertThat(undo.getPartyType()).isEqualTo(match.getPartyType());
        assertThat(undo.getPartyId()).isEqualTo(match.getPartyId());
        assertThat(undo.getControlAccountId()).isEqualTo(match.getControlAccountId());
        assertThat(undo.getAllocatedBy()).as("who undid it, not who matched it").isEqualTo(undoer);
        assertThat(match.getKind()).as("the match itself is untouched").isEqualTo(Allocation.Kind.APPLY);
    }

    @Test
    @DisplayName("only a saved match can be undone: not an undo, and not one that was never stored")
    void onlyAMatchIsUndone() {
        Allocation match = saved(Allocation.apply(item(true, "100", "100"), item(false, "100", "100"), new BigDecimal("100"), ACTOR));
        Allocation undo = saved(Allocation.unapply(match, ACTOR));
        Allocation unsaved = Allocation.apply(item(true, "100", "100"), item(false, "100", "100"), new BigDecimal("100"), ACTOR);

        assertThatThrownBy(() -> Allocation.unapply(undo, ACTOR)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Allocation.unapply(unsaved, ACTOR)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Allocation.unapply(null, ACTOR)).isInstanceOf(NullPointerException.class);
    }
}
