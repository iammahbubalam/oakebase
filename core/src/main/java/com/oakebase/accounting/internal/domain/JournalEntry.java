package com.oakebase.accounting.internal.domain;

import com.oakebase.accounting.api.type.JournalEntryKind;
import com.oakebase.accounting.api.type.SourceDocType;
import com.oakebase.platform.api.error.DomainException;
import com.oakebase.shared.LifecycleStatus;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UuidGenerator;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import static com.oakebase.accounting.internal.error.AccountingError.ACCOUNT_NOT_POSTABLE;
import static com.oakebase.accounting.internal.error.AccountingError.ACCOUNT_ORGANIZATION_MISMATCH;
import static com.oakebase.accounting.internal.error.AccountingError.CANNOT_REVERSE_A_REVERSAL;
import static com.oakebase.accounting.internal.error.AccountingError.JOURNAL_LINE_DEBIT_XOR_CREDIT;
import static com.oakebase.accounting.internal.error.AccountingError.JOURNAL_LINE_DUE_NEEDS_PARTY;
import static com.oakebase.accounting.internal.error.AccountingError.JOURNAL_LINE_PARTNER_AMBIGUOUS;
import static com.oakebase.accounting.internal.error.AccountingError.JOURNAL_NOT_BALANCED;
import static com.oakebase.accounting.internal.error.AccountingError.JOURNAL_TOO_FEW_LINES;

/**
 * A balanced set of journal lines — the unit of everything the general ledger records (spec §9).
 * Append-only: no {@code AuditableEntity} (that base carries {@code updated_at} and
 * {@code @Version}, which an append-only row must never have — guide §6.2), no setter, no
 * {@code update}. A mistake is fixed with {@link #reverse}, which builds a new mirror entry and
 * never touches this one.
 *
 * <p>Every invariant here has a database twin (spec §9.3): the {@code >= 2 lines} and
 * {@code Σ debits = Σ credits} checks are re-run by the deferred {@code assert_entry_balanced()}
 * constraint trigger at COMMIT, so a repair script or a future code path that bypasses this
 * factory still cannot leave the books unbalanced. The aggregate is the fast, clean-error copy;
 * the trigger is the guarantee.
 */
@Entity
@Table(name = "journal_entry", schema = "accounting")
public class JournalEntry {

    /** Money is {@code numeric(19,4)}; compare and store at that scale so a client's extra digits
     *  cannot make a balanced entry round to an unbalanced row. */
    private static final int MONEY_SCALE = 4;

    @Id
    @UuidGenerator(style = UuidGenerator.Style.VERSION_7)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "entry_no", nullable = false, length = 30, updatable = false)
    private String entryNo;

    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    @Column(name = "fiscal_period_id", nullable = false, updatable = false)
    private UUID fiscalPeriodId;

    @Column(name = "occurred_at", nullable = false, updatable = false)
    private Instant occurredAt;

    @Column(name = "source_doc_type", nullable = false, length = 50, updatable = false)
    private String sourceDocType;

    @Column(name = "source_doc_id", updatable = false)
    private UUID sourceDocId;

    @Column(name = "reversal_of_id", updatable = false)
    private UUID reversalOfId;

    @Column(name = "memo", length = 500, updatable = false)
    private String memo;

    /** What kind of entry this is - derived from the source type today; see {@link JournalEntryKind}. */
    @Enumerated(EnumType.STRING)
    @Column(name = "entry_kind", nullable = false, length = 30, updatable = false)
    private JournalEntryKind entryKind;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "created_by", updatable = false)
    private UUID createdBy;

    @OneToMany(mappedBy = "entry", cascade = CascadeType.ALL)
    @OrderBy("lineNo ASC")
    private List<JournalLine> lines = new ArrayList<>();

    protected JournalEntry() {
    }

    private JournalEntry(UUID organizationId, FiscalPeriod period, Instant occurredAt,
                         String sourceDocType, UUID sourceDocId, UUID reversalOfId, String memo,
                         String entryNo, UUID createdBy, JournalEntryKind entryKind) {
        this.organizationId = Objects.requireNonNull(organizationId, "organizationId");
        this.fiscalPeriodId = period.getId();
        this.occurredAt = Objects.requireNonNull(occurredAt, "occurredAt");
        this.sourceDocType = Objects.requireNonNull(sourceDocType, "sourceDocType");
        this.sourceDocId = sourceDocId;
        this.reversalOfId = reversalOfId;
        this.memo = memo;
        this.entryNo = Objects.requireNonNull(entryNo, "entryNo");
        this.createdBy = createdBy;
        this.entryKind = Objects.requireNonNull(entryKind, "entryKind");
    }

    /**
     * Validates and builds a balanced entry. {@code period} is the open fiscal period the service
     * resolved {@code occurredAt} into and locked; {@code entryNo} the gapless number it allocated.
     */
    public static JournalEntry post(UUID organizationId, FiscalPeriod period,
                                    Instant occurredAt, String sourceDocType, UUID sourceDocId,
                                    String memo, String entryNo, UUID createdBy,
                                    List<PostingLine> lines) {
        Objects.requireNonNull(period, "period");
        Objects.requireNonNull(lines, "lines");
        period.requireOpen();
        if (lines.size() < 2) {
            throw new DomainException(JOURNAL_TOO_FEW_LINES,
                    "a journal entry needs at least 2 lines, had " + lines.size());
        }

        JournalEntry entry = new JournalEntry(organizationId, period, occurredAt,
                sourceDocType, sourceDocId, null, memo, entryNo, createdBy, JournalEntryKind.of(sourceDocType));

        BigDecimal totalDebit = BigDecimal.ZERO;
        BigDecimal totalCredit = BigDecimal.ZERO;
        int lineNo = 1;
        for (PostingLine line : lines) {
            BigDecimal debit = scale(line.debit());
            BigDecimal credit = scale(line.credit());
            validateAmounts(lineNo, debit, credit);
            validatePartner(lineNo, line.customerId(), line.supplierId());
            validateDue(lineNo, line.dueOn(), line.customerId(), line.supplierId());
            requirePostableInOrg(organizationId, line.account());
            line.account().requirePostableFrom(sourceDocType);

            entry.lines.add(new JournalLine(entry, lineNo, line.account().getId(), debit, credit,
                    "BDT", line.customerId(), line.supplierId(), line.projectId(),
                    line.locationId(), line.orgUnitId(), line.dimensions() == null ? Map.of() : line.dimensions(),
                    line.description(), line.determinationRuleId(), line.dueOn()));
            totalDebit = totalDebit.add(debit);
            totalCredit = totalCredit.add(credit);
            lineNo++;
        }

        if (totalDebit.compareTo(totalCredit) != 0) {
            throw new DomainException(JOURNAL_NOT_BALANCED,
                    "debits " + totalDebit.toPlainString() + " do not equal credits "
                            + totalCredit.toPlainString());
        }
        return entry;
    }

    /**
     * Builds the reversing mirror of this entry into {@code period} (the open period the service
     * resolved for the reversal's own {@code occurredAt}), every line's debit and credit swapped.
     * The caller has already checked this entry has not been reversed before.
     */
    public JournalEntry reverse(FiscalPeriod period, Instant occurredAt, String entryNo,
                                UUID createdBy) {
        // A reversing entry is marked by its source_doc_type, and may not be reversed again.
        if (SourceDocType.REVERSAL.equals(sourceDocType)) {
            throw new DomainException(CANNOT_REVERSE_A_REVERSAL,
                    "entry " + this.entryNo + " is itself a reversal and cannot be reversed");
        }
        period.requireOpen();

        JournalEntry mirror = new JournalEntry(organizationId, period, occurredAt,
                SourceDocType.REVERSAL, sourceDocId, id, "Reversal of " + this.entryNo, entryNo, createdBy,
                entryKind);
        int lineNo = 1;
        for (JournalLine line : lines) {
            mirror.lines.add(new JournalLine(mirror, lineNo++, line.getAccountId(),
                    line.getCredit(), line.getDebit(), line.getCurrencyCode(), line.getCustomerId(),
                    line.getSupplierId(), line.getProjectId(), line.getLocationId(), line.getOrgUnitId(),
                    line.getDimensions(), line.getDescription(), line.getDeterminationRuleId(), null));
        }
        return mirror;
    }

    private static void validateAmounts(int lineNo, BigDecimal debit, BigDecimal credit) {
        if (debit.signum() < 0 || credit.signum() < 0
                || (debit.signum() == 0) == (credit.signum() == 0)) {
            throw new DomainException(JOURNAL_LINE_DEBIT_XOR_CREDIT,
                    "line " + lineNo + " must carry a debit or a credit, not both and not neither");
        }
    }

    /** A due date belongs to a receivable or payable line - the one that names a party (core plan 43, X3e). */
    private static void validateDue(int lineNo, LocalDate dueOn, UUID customerId, UUID supplierId) {
        if (dueOn != null && customerId == null && supplierId == null) {
            throw new DomainException(JOURNAL_LINE_DUE_NEEDS_PARTY,
                    "line " + lineNo + " has a due date but names no customer or supplier");
        }
    }

    private static void validatePartner(int lineNo, UUID customerId, UUID supplierId) {
        if (customerId != null && supplierId != null) {
            throw new DomainException(JOURNAL_LINE_PARTNER_AMBIGUOUS,
                    "line " + lineNo + " is tagged with both a customer and a supplier");
        }
    }

    private static void requirePostableInOrg(UUID organizationId, LedgerAccount account) {
        if (!account.getOrganizationId().equals(organizationId)) {
            throw new DomainException(ACCOUNT_ORGANIZATION_MISMATCH,
                    "account " + account.getCode() + " belongs to another organization");
        }
        if (!account.isPostable() || account.getStatus() != LifecycleStatus.ACTIVE) {
            throw new DomainException(ACCOUNT_NOT_POSTABLE,
                    "account " + account.getCode() + " is a heading or archived; only postable "
                            + "active accounts receive lines");
        }
    }

    private static BigDecimal scale(BigDecimal amount) {
        return (amount == null ? BigDecimal.ZERO : amount).setScale(MONEY_SCALE, RoundingMode.HALF_UP);
    }

    public UUID getId() {
        return id;
    }

    public String getEntryNo() {
        return entryNo;
    }

    public UUID getOrganizationId() {
        return organizationId;
    }

    /** Who posted it: the signed-in principal at the time, or {@code null} for an entry the system itself posted. */
    public UUID getCreatedBy() {
        return createdBy;
    }

    public UUID getFiscalPeriodId() {
        return fiscalPeriodId;
    }

    public Instant getOccurredAt() {
        return occurredAt;
    }

    public String getSourceDocType() {
        return sourceDocType;
    }

    public UUID getSourceDocId() {
        return sourceDocId;
    }

    public UUID getReversalOfId() {
        return reversalOfId;
    }

    public String getMemo() {
        return memo;
    }

    public JournalEntryKind getEntryKind() {
        return entryKind;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public List<JournalLine> getLines() {
        return List.copyOf(lines);
    }

    @Override
    public final boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        return other instanceof JournalEntry that && id != null && id.equals(that.getId());
    }

    @Override
    public final int hashCode() {
        return JournalEntry.class.hashCode();
    }
}
