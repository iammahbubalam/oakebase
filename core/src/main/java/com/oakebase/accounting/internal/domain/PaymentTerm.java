package com.oakebase.accounting.internal.domain;

import com.oakebase.accounting.api.view.InstalmentView;
import com.oakebase.platform.api.error.CommonError;
import com.oakebase.platform.api.error.DomainException;
import com.oakebase.platform.api.jpa.AuditableEntity;
import com.oakebase.shared.Code;
import com.oakebase.shared.LifecycleStatus;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Embeddable;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OrderColumn;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import static com.oakebase.accounting.internal.error.AccountingError.PAYMENT_TERM_INVALID;

/**
 * How an invoice or a bill falls due (core plan 43, X3e): one or more instalments, each a share of the total and a number of
 * days after the document's date. "30 days net" is one line of 100% at 30; "half now, half in 30 days" is two.
 *
 * <p>Configuration, not history: the lines are fixed at creation (a different schedule is a different term - the database
 * refuses to change them), and a document does not remember its term, the dates it chose are on its receivable or payable
 * lines. A term can be archived so no new document uses it.
 *
 * <p>What a schedule is (shares, days, rounding) is this class's; that the code is free in the organization is the
 * service's.
 */
@Entity
@Table(name = "payment_term", schema = "accounting")
public class PaymentTerm extends AuditableEntity {

    public static final int MAX_LINES = 12;
    public static final int MAX_DAYS = 3650;
    private static final BigDecimal HUNDRED = new BigDecimal("100");

    /** A share of the total, falling due this many days after the document's date. */
    @Embeddable
    public record TermLine(
            @Column(name = "percent", nullable = false, precision = 7, scale = 4, updatable = false) BigDecimal percent,
            @Column(name = "days", nullable = false, updatable = false) int days) {
    }

    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    @Column(name = "code", nullable = false, length = 20, updatable = false)
    private Code code;

    @Column(name = "name", nullable = false, length = 100)
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private LifecycleStatus status = LifecycleStatus.ACTIVE;

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "payment_term_line", schema = "accounting", joinColumns = @JoinColumn(name = "payment_term_id"))
    @OrderColumn(name = "line_no")
    private List<TermLine> lines = new ArrayList<>();

    protected PaymentTerm() {
    }

    private PaymentTerm(UUID organizationId, Code code, String name, List<TermLine> lines) {
        this.organizationId = Objects.requireNonNull(organizationId, "organizationId");
        this.code = Objects.requireNonNull(code, "code");
        this.name = Objects.requireNonNull(name, "name");
        this.lines = new ArrayList<>(lines);
    }

    /**
     * @throws DomainException {@code PAYMENT_TERM_INVALID} if the lines are not 1 to 12, each a percent above zero and at most
     *                         100 with days from 0 to {@value #MAX_DAYS}, days strictly increasing, percents adding to 100
     */
    public static PaymentTerm create(UUID organizationId, Code code, String name, List<TermLine> lines) {
        Objects.requireNonNull(lines, "lines");
        if (name == null || name.isBlank() || name.length() > 100) {
            throw new DomainException(PAYMENT_TERM_INVALID, "a payment term needs a name of at most 100 characters");
        }
        if (lines.isEmpty() || lines.size() > MAX_LINES) {
            throw new DomainException(PAYMENT_TERM_INVALID,
                    "a payment term has between 1 and " + MAX_LINES + " instalments, not " + lines.size());
        }
        BigDecimal total = BigDecimal.ZERO;
        int previousDays = -1;
        for (TermLine line : lines) {
            if (line == null || line.percent() == null || line.percent().signum() <= 0 || line.percent().compareTo(HUNDRED) > 0
                    || line.percent().scale() > 4) {
                throw new DomainException(PAYMENT_TERM_INVALID,
                        "each instalment is a percent above 0 and at most 100, with at most four decimals");
            }
            if (line.days() < 0 || line.days() > MAX_DAYS) {
                throw new DomainException(PAYMENT_TERM_INVALID, "the days of an instalment run from 0 to " + MAX_DAYS);
            }
            if (line.days() <= previousDays) {
                throw new DomainException(PAYMENT_TERM_INVALID, "the days of the instalments must strictly increase");
            }
            previousDays = line.days();
            total = total.add(line.percent());
        }
        if (total.compareTo(HUNDRED) != 0) {
            throw new DomainException(PAYMENT_TERM_INVALID,
                    "the instalments add up to " + total.stripTrailingZeros().toPlainString() + "%, not 100%");
        }
        return new PaymentTerm(organizationId, code, name.strip(), lines);
    }

    /**
     * The instalments of {@code total} from {@code from}: each line's share rounded to money scale (half up), a share that
     * rounds to nothing dropped, the last taking the remainder - so every instalment is positive and they add up to
     * {@code total} exactly.
     */
    public List<InstalmentView> schedule(BigDecimal total, LocalDate from) {
        Objects.requireNonNull(from, "from");
        if (total == null || total.signum() <= 0) {
            throw new IllegalArgumentException("total must be positive");
        }
        BigDecimal remaining = total.setScale(4, RoundingMode.HALF_UP);
        List<InstalmentView> out = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            TermLine line = lines.get(i);
            boolean last = i == lines.size() - 1;
            BigDecimal amount = last ? remaining
                    : total.multiply(line.percent()).divide(HUNDRED, 4, RoundingMode.HALF_UP).min(remaining);
            if (amount.signum() > 0) {
                out.add(new InstalmentView(from.plusDays(line.days()), amount));
                remaining = remaining.subtract(amount);
            }
        }
        return out;
    }

    /** The day the final instalment of the term falls due, counted from {@code from}. */
    public LocalDate lastDueOn(LocalDate from) {
        Objects.requireNonNull(from, "from");
        return from.plusDays(lines.getLast().days());
    }

    public void archive() {
        if (status == LifecycleStatus.ARCHIVED) {
            throw new DomainException(CommonError.ALREADY_ARCHIVED, "payment term " + getId() + " is already archived");
        }
        status = LifecycleStatus.ARCHIVED;
    }

    public UUID getOrganizationId() {
        return organizationId;
    }

    public Code getCode() {
        return code;
    }

    public String getName() {
        return name;
    }

    public LifecycleStatus getStatus() {
        return status;
    }

    public boolean isActive() {
        return status.isActive();
    }

    public List<TermLine> getLines() {
        return List.copyOf(lines);
    }
}
