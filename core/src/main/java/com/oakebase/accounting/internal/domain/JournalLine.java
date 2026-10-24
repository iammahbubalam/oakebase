package com.oakebase.accounting.internal.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.UuidGenerator;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;

/**
 * One line of a {@link JournalEntry}. Append-only, like its parent — every field is fixed at
 * construction, there is no setter and no {@code update}, and the database's
 * {@code journal_line_append_only} trigger is the real guarantee. Built only by
 * {@link JournalEntry#post}/{@link JournalEntry#reverse}; the package-private constructor is how.
 */
@Entity
@Table(name = "journal_line", schema = "accounting")
public class JournalLine {

    @Id
    @UuidGenerator(style = UuidGenerator.Style.VERSION_7)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "journal_entry_id", nullable = false, updatable = false)
    private JournalEntry entry;

    @Column(name = "line_no", nullable = false, updatable = false)
    private short lineNo;

    @Column(name = "account_id", nullable = false, updatable = false)
    private UUID accountId;

    @Column(name = "debit", nullable = false, precision = 19, scale = 4, updatable = false)
    private BigDecimal debit;

    @Column(name = "credit", nullable = false, precision = 19, scale = 4, updatable = false)
    private BigDecimal credit;

    @Column(name = "currency_code", nullable = false, length = 3, updatable = false)
    private String currencyCode;

    @Column(name = "customer_id", updatable = false)
    private UUID customerId;

    @Column(name = "supplier_id", updatable = false)
    private UUID supplierId;

    @Column(name = "project_id", updatable = false)
    private UUID projectId;

    /** The place the business happened, as it was when posted - stamped, never looked up (rule 19). */
    @Column(name = "location_id", updatable = false)
    private UUID locationId;

    /** The org unit that answered for that place when this was posted. */
    @Column(name = "org_unit_id", updatable = false)
    private UUID orgUnitId;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "dimensions", nullable = false, updatable = false)
    private Map<String, Object> dimensions;

    @Column(name = "description", length = 500, updatable = false)
    private String description;

    /** The posting rule that chose this line's account, or null - stamped, never looked up (core plan 43, X1c). */
    @Column(name = "determination_rule_id", updatable = false)
    private UUID determinationRuleId;

    /** When a receivable or payable line falls due - one line per instalment (core plan 43, X3e); null when nothing says. */
    @Column(name = "due_on", updatable = false)
    private LocalDate dueOn;

    protected JournalLine() {
    }

    JournalLine(JournalEntry entry, int lineNo, UUID accountId, BigDecimal debit, BigDecimal credit,
                String currencyCode, UUID customerId, UUID supplierId, UUID projectId,
                UUID locationId, UUID orgUnitId, Map<String, Object> dimensions, String description,
                UUID determinationRuleId, LocalDate dueOn) {
        this.entry = entry;
        this.lineNo = (short) lineNo;
        this.accountId = accountId;
        this.debit = debit;
        this.credit = credit;
        this.currencyCode = currencyCode;
        this.customerId = customerId;
        this.supplierId = supplierId;
        this.projectId = projectId;
        this.locationId = locationId;
        this.orgUnitId = orgUnitId;
        this.dimensions = dimensions;
        this.description = description;
        this.determinationRuleId = determinationRuleId;
        this.dueOn = dueOn;
    }

    public UUID getId() {
        return id;
    }

    public LocalDate getDueOn() {
        return dueOn;
    }

    public short getLineNo() {
        return lineNo;
    }

    public UUID getAccountId() {
        return accountId;
    }

    public BigDecimal getDebit() {
        return debit;
    }

    public BigDecimal getCredit() {
        return credit;
    }

    public String getCurrencyCode() {
        return currencyCode;
    }

    public UUID getCustomerId() {
        return customerId;
    }

    public UUID getSupplierId() {
        return supplierId;
    }

    public UUID getProjectId() {
        return projectId;
    }

    public UUID getLocationId() {
        return locationId;
    }

    public UUID getOrgUnitId() {
        return orgUnitId;
    }

    public Map<String, Object> getDimensions() {
        return dimensions;
    }

    public String getDescription() {
        return description;
    }

    public UUID getDeterminationRuleId() {
        return determinationRuleId;
    }

    @Override
    public final boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        return other instanceof JournalLine that && id != null && id.equals(that.getId());
    }

    @Override
    public final int hashCode() {
        return JournalLine.class.hashCode();
    }
}
