package com.oakebase.organization.internal.domain;

import com.oakebase.shared.Code;
import com.oakebase.shared.Text;
import com.oakebase.platform.api.jpa.LifecycleEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import java.time.ZoneId;

/**
 * A legal entity: the company that owns a chart of accounts and a fiscal calendar.
 *
 * <p>The accounting boundary. Org units and locations are subdivisions of one organization; they
 * share its books, its currency and its fiscal year.
 */
@Entity
@Table(name = "organization", schema = "organization")
public class Organization extends LifecycleEntity {

    private static final int CURRENCY_LENGTH = 3;

    @Column(name = "name", nullable = false, length = 200)
    private String name;

    @Column(name = "legal_name", length = 200)
    private String legalName;

    @Column(name = "bin", length = 20)
    private String bin;

    @Column(name = "base_currency", nullable = false, length = CURRENCY_LENGTH)
    private String baseCurrency;

    @Column(name = "fiscal_year_start_month", nullable = false)
    private short fiscalYearStartMonth;

    @Column(name = "timezone", nullable = false, length = 50)
    private String timezone;

    protected Organization() {
    }

    private Organization(Code code, String name, String legalName, String bin,
                         String baseCurrency, int fiscalYearStartMonth, String timezone) {
        super(code);
        this.name = Text.required(name, "name");
        this.legalName = Text.trimToNull(legalName);
        this.bin = Text.trimToNull(bin);
        this.baseCurrency = validCurrency(baseCurrency);
        this.fiscalYearStartMonth = validFiscalMonth(fiscalYearStartMonth);
        this.timezone = validTimezone(timezone);
    }

    public static Organization create(Code code, String name, String legalName, String bin,
                                      String baseCurrency, int fiscalYearStartMonth,
                                      String timezone) {
        return new Organization(code, name, legalName, bin,
                baseCurrency, fiscalYearStartMonth, timezone);
    }

    /**
     * Everything an organization may change. {@code code} is absent by design.
     *
     * <p>{@code baseCurrency} is absent too, and more sharply: once a journal line exists, the
     * currency of the books is settled. Changing it would silently reinterpret every historical
     * amount. A currency change is a new set of books, not an edit.
     */
    public void update(String name, String legalName, String bin,
                       int fiscalYearStartMonth, String timezone) {
        requireActive();
        this.name = Text.required(name, "name");
        this.legalName = Text.trimToNull(legalName);
        this.bin = Text.trimToNull(bin);
        this.fiscalYearStartMonth = validFiscalMonth(fiscalYearStartMonth);
        this.timezone = validTimezone(timezone);
    }

    // ---------------------------------------------------------------- invariants

    private static String validCurrency(String currency) {
        String value = Text.required(currency, "baseCurrency").toUpperCase(java.util.Locale.ROOT);
        if (value.length() != CURRENCY_LENGTH || !value.chars().allMatch(Character::isLetter)) {
            throw new IllegalArgumentException("baseCurrency must be an ISO 4217 code: " + value);
        }
        return value;
    }

    private static short validFiscalMonth(int month) {
        if (month < 1 || month > 12) {
            throw new IllegalArgumentException("fiscalYearStartMonth must be 1-12, was " + month);
        }
        return (short) month;
    }

    /**
     * Rejected early because a bad zone would not surface until a fiscal period boundary is
     * computed — months later, in a report nobody is watching.
     */
    private static String validTimezone(String zone) {
        String value = Text.required(zone, "timezone");
        try {
            ZoneId.of(value);
        } catch (java.time.DateTimeException e) {
            throw new IllegalArgumentException("timezone must be a valid IANA zone id: " + value);
        }
        return value;
    }

    // ---------------------------------------------------------------- accessors

    public String getName() {
        return name;
    }

    public String getLegalName() {
        return legalName;
    }

    public String getBin() {
        return bin;
    }

    public String getBaseCurrency() {
        return baseCurrency;
    }

    public short getFiscalYearStartMonth() {
        return fiscalYearStartMonth;
    }

    /** Accounting asks for this when deciding where a day, and a period, ends. */
    public ZoneId getTimezone() {
        return ZoneId.of(timezone);
    }

    @Override
    protected String describe() {
        return "organization " + getCode();
    }
}
