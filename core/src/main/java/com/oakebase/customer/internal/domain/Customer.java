package com.oakebase.customer.internal.domain;

import com.oakebase.customer.api.type.CustomerSource;
import com.oakebase.customer.api.type.CustomerStage;
import com.oakebase.customer.api.type.PriceCategory;
import com.oakebase.platform.api.error.CommonError;
import com.oakebase.platform.api.error.DomainException;
import com.oakebase.platform.api.jpa.LifecycleEntity;
import com.oakebase.shared.Code;
import com.oakebase.shared.Text;
import jakarta.persistence.Column;
import jakarta.persistence.EnumType;
import jakarta.persistence.Entity;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

import static com.oakebase.customer.internal.error.CustomerError.INVALID_STAGE_TRANSITION;

/**
 * The foundation a future CRM gets built on top of — see plan 07's "Why". Two axes, kept
 * deliberately separate: {@link #getStatus()} (inherited) answers "is this row usable at all";
 * {@link #stage} answers "have they bought from us yet." A dead-end lead and an accidentally-
 * archived customer are different facts and must not share one column.
 *
 * <p><strong>{@link #stage} is never set by a raw setter</strong> — only through
 * {@link #qualify()}, {@link #convert()}, {@link #deactivate()} and {@link #reactivate()}, the same
 * "state transitions are commands" rule every document in this codebase follows. See the class-level
 * transition table in plan 07.
 *
 * <p>No balance, no exposure — what is owed to a customer is {@code accounting}'s AR ledger, tagged
 * with this customer's id (rule 1). {@code creditLimit}/{@code paymentTermsDays} are policy this
 * module owns; the running total is a different module's question entirely.
 */
@Entity
@Table(name = "customer", schema = "customer")
public class Customer extends LifecycleEntity {

    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    @Column(name = "name", nullable = false, length = 200)
    private String name;

    @Column(name = "legal_name", length = 200)
    private String legalName;

    @Column(name = "bin", length = 20)
    private String bin;

    @Enumerated(EnumType.STRING)
    @Column(name = "stage", nullable = false, length = 20)
    private CustomerStage stage;

    @Column(name = "converted_at")
    private Instant convertedAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "source", nullable = false, length = 20)
    private CustomerSource source;

    @Column(name = "external_reference", length = 100)
    private String externalReference;

    @Column(name = "category", length = 50)
    private String category;

    /** Normalized ({@link PhoneNumber}); unique within the organization. */
    @Column(name = "phone", length = 20)
    private String phone;

    @Enumerated(EnumType.STRING)
    @Column(name = "price_category", length = 20)
    private PriceCategory priceCategory;

    @Column(name = "assigned_to")
    private UUID assignedTo;

    @Column(name = "credit_limit", precision = 19, scale = 4)
    private BigDecimal creditLimit;

    @Column(name = "payment_terms_days")
    private Integer paymentTermsDays;

    @Column(name = "notes", columnDefinition = "text")
    private String notes;

    protected Customer() {
    }

    private Customer(UUID organizationId, Code code, String name, String legalName, String bin,
                     CustomerStage stage, CustomerSource source, String externalReference,
                     String category, String phone, PriceCategory priceCategory, UUID assignedTo,
                     BigDecimal creditLimit, Integer paymentTermsDays, String notes) {
        super(code);
        this.organizationId = Objects.requireNonNull(organizationId, "organizationId");
        this.stage = Objects.requireNonNull(stage, "stage");
        // A customer entered directly at CUSTOMER stage (an existing, already-transacting
        // relationship being recorded, not a fresh lead) is converted from the moment it exists.
        this.convertedAt = stage == CustomerStage.CUSTOMER ? Instant.now() : null;
        apply(name, legalName, bin, source, externalReference, category, phone, priceCategory,
                assignedTo, creditLimit, paymentTermsDays, notes);
    }

    /** @param organizationId an organization the caller has already confirmed exists and is active */
    public static Customer create(UUID organizationId, Code code, String name, String legalName,
                                  String bin, CustomerStage stage, CustomerSource source,
                                  String externalReference, String category, String phone,
                                  PriceCategory priceCategory, UUID assignedTo,
                                  BigDecimal creditLimit, Integer paymentTermsDays, String notes) {
        return new Customer(organizationId, code, name, legalName, bin, stage, source,
                externalReference, category, phone, priceCategory, assignedTo, creditLimit,
                paymentTermsDays, notes);
    }

    /**
     * Everything a customer may change through an ordinary edit. {@code code},
     * {@code organizationId}, {@code stage} and {@code convertedAt} are absent — stage is reachable
     * only through {@link #qualify()}/{@link #convert()}/{@link #deactivate()}/
     * {@link #reactivate()}.
     */
    public void update(String name, String legalName, String bin, CustomerSource source,
                       String externalReference, String category, String phone,
                       PriceCategory priceCategory, UUID assignedTo,
                       BigDecimal creditLimit, Integer paymentTermsDays, String notes) {
        requireActive();
        apply(name, legalName, bin, source, externalReference, category, phone, priceCategory,
                assignedTo, creditLimit, paymentTermsDays, notes);
    }

    private void apply(String name, String legalName, String bin, CustomerSource source,
                       String externalReference, String category, String phone,
                       PriceCategory priceCategory, UUID assignedTo,
                       BigDecimal creditLimit, Integer paymentTermsDays, String notes) {
        this.name = Text.required(name, "name");
        this.legalName = Text.trimToNull(legalName);
        this.bin = Text.trimToNull(bin);
        this.source = Objects.requireNonNull(source, "source");
        this.externalReference = Text.trimToNull(externalReference);
        this.category = Text.trimToNull(category);
        this.phone = PhoneNumber.normalize(phone);
        this.priceCategory = priceCategory;
        this.assignedTo = assignedTo;
        this.creditLimit = requireNotNegativeIfPresent(creditLimit, "creditLimit");
        this.paymentTermsDays = requireNotNegativeIfPresent(paymentTermsDays, "paymentTermsDays");
        this.notes = Text.trimToNull(notes);
    }

    // ---------------------------------------------------------------- stage transitions
    //
    // See plan 07's transition table. convert() and deactivate() are idempotent from their own
    // target stage — repeating them is a no-op, not an error, matching this codebase's general
    // idempotent-command preference; qualify() and reactivate() are not, because "qualify a lead"
    // repeated from PROSPECT is a caller mistake worth surfacing, not a harmless retry.

    /** LEAD → PROSPECT. Optional step — {@link #convert()} may skip it entirely. */
    public void qualify() {
        requireActive();
        requireStage(CustomerStage.LEAD);
        stage = CustomerStage.PROSPECT;
    }

    /** LEAD, PROSPECT or INACTIVE → CUSTOMER. A no-op if already CUSTOMER. */
    public void convert() {
        requireActive();
        if (stage == CustomerStage.CUSTOMER) {
            return;
        }
        stage = CustomerStage.CUSTOMER;
        if (convertedAt == null) {
            convertedAt = Instant.now();
        }
    }

    /** Any stage → INACTIVE. A no-op if already INACTIVE. */
    public void deactivate() {
        requireActive();
        stage = CustomerStage.INACTIVE;
    }

    /**
     * INACTIVE → LEAD. Always returns to the top of the funnel rather than trying to resume where
     * the relationship left off — the simpler default; see plan 07's open question if a returning
     * customer should instead resume as PROSPECT or CUSTOMER.
     */
    public void reactivate() {
        requireActive();
        requireStage(CustomerStage.INACTIVE);
        stage = CustomerStage.LEAD;
    }

    private void requireStage(CustomerStage expected) {
        if (stage != expected) {
            throw new DomainException(INVALID_STAGE_TRANSITION,
                    describe() + " is at stage " + stage + ", not " + expected);
        }
    }

    // Belt and braces with the database CHECK, same reasoning as Supplier's identical guard.
    private static BigDecimal requireNotNegativeIfPresent(BigDecimal value, String field) {
        if (value != null && value.compareTo(BigDecimal.ZERO) < 0) {
            throw new DomainException(CommonError.VALIDATION_FAILED,
                    field + " must not be negative, was " + value);
        }
        return value;
    }

    private static Integer requireNotNegativeIfPresent(Integer value, String field) {
        if (value != null && value < 0) {
            throw new DomainException(CommonError.VALIDATION_FAILED,
                    field + " must not be negative, was " + value);
        }
        return value;
    }

    public UUID getOrganizationId() {
        return organizationId;
    }

    public String getName() {
        return name;
    }

    public String getLegalName() {
        return legalName;
    }

    public String getBin() {
        return bin;
    }

    public CustomerStage getStage() {
        return stage;
    }

    public Instant getConvertedAt() {
        return convertedAt;
    }

    public CustomerSource getSource() {
        return source;
    }

    public String getExternalReference() {
        return externalReference;
    }

    public String getCategory() {
        return category;
    }

    public String getPhone() {
        return phone;
    }

    public PriceCategory getPriceCategory() {
        return priceCategory;
    }

    public UUID getAssignedTo() {
        return assignedTo;
    }

    public BigDecimal getCreditLimit() {
        return creditLimit;
    }

    public Integer getPaymentTermsDays() {
        return paymentTermsDays;
    }

    public String getNotes() {
        return notes;
    }

    @Override
    protected String describe() {
        return "customer " + getCode();
    }
}
