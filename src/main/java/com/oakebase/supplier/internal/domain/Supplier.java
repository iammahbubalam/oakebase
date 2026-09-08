package com.oakebase.supplier.internal.domain;

import com.oakebase.platform.api.error.CommonError;
import com.oakebase.platform.api.error.DomainException;
import com.oakebase.platform.api.jpa.LifecycleEntity;
import com.oakebase.shared.Code;
import com.oakebase.shared.Text;
import com.oakebase.supplier.api.type.MobileBankingProvider;
import com.oakebase.supplier.api.type.PreferredPaymentMethod;
import com.oakebase.supplier.api.type.SupplierKind;
import jakarta.persistence.Column;
import jakarta.persistence.EnumType;
import jakarta.persistence.Entity;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import java.util.Objects;
import java.util.UUID;

/**
 * The sourcing/vendor master — deliberately lean. See plan 06's "Why": individual farmers/
 * collectors are a first-class case for this business, not an edge case, alongside registered
 * companies; mobile banking is a normal settlement channel here, not a fallback.
 *
 * <p><strong>{@link #supplierKind} is never cross-validated against the identity or settlement
 * fields.</strong> A clean rule (individuals carry an NID, companies carry a BIN) would not survive
 * contact with real suppliers, who are messier than that — a sole proprietor might hold both. This
 * stays a classification tag, not a constraint on which other fields may be filled in.
 *
 * <p>No balance, no exposure — what is owed to a supplier is {@code accounting}'s AP ledger, tagged
 * with this supplier's id (rule 1). {@code paymentTermsDays} and {@code leadTimeDays} are the
 * supplier's own stated policy, never a running total.
 */
@Entity
@Table(name = "supplier", schema = "supplier")
public class Supplier extends LifecycleEntity {

    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    @Column(name = "name", nullable = false, length = 200)
    private String name;

    @Column(name = "legal_name", length = 200)
    private String legalName;

    @Enumerated(EnumType.STRING)
    @Column(name = "supplier_kind", nullable = false, length = 20)
    private SupplierKind supplierKind;

    @Column(name = "national_id", length = 30)
    private String nationalId;

    @Column(name = "bin", length = 20)
    private String bin;

    @Column(name = "tin", length = 20)
    private String tin;

    @Column(name = "trade_license_no", length = 50)
    private String tradeLicenseNo;

    @Column(name = "category", length = 50)
    private String category;

    @Column(name = "payment_terms_days")
    private Integer paymentTermsDays;

    @Column(name = "lead_time_days")
    private Integer leadTimeDays;

    @Column(name = "is_preferred", nullable = false)
    private boolean preferred;

    @Enumerated(EnumType.STRING)
    @Column(name = "preferred_payment_method", length = 20)
    private PreferredPaymentMethod preferredPaymentMethod;

    @Column(name = "bank_name", length = 200)
    private String bankName;

    @Column(name = "bank_branch", length = 200)
    private String bankBranch;

    @Column(name = "bank_account_number", length = 50)
    private String bankAccountNumber;

    @Column(name = "bank_routing_number", length = 20)
    private String bankRoutingNumber;

    @Enumerated(EnumType.STRING)
    @Column(name = "mobile_banking_provider", length = 20)
    private MobileBankingProvider mobileBankingProvider;

    @Column(name = "mobile_banking_number", length = 20)
    private String mobileBankingNumber;

    @Column(name = "website", length = 200)
    private String website;

    @Column(name = "notes", columnDefinition = "text")
    private String notes;

    protected Supplier() {
    }

    private Supplier(UUID organizationId, Code code, String name, String legalName,
                     SupplierKind supplierKind, String nationalId, String bin, String tin,
                     String tradeLicenseNo, String category, Integer paymentTermsDays,
                     Integer leadTimeDays, boolean preferred,
                     PreferredPaymentMethod preferredPaymentMethod, String bankName,
                     String bankBranch, String bankAccountNumber, String bankRoutingNumber,
                     MobileBankingProvider mobileBankingProvider, String mobileBankingNumber,
                     String website, String notes) {
        super(code);
        this.organizationId = Objects.requireNonNull(organizationId, "organizationId");
        apply(name, legalName, supplierKind, nationalId, bin, tin, tradeLicenseNo, category,
                paymentTermsDays, leadTimeDays, preferred, preferredPaymentMethod, bankName,
                bankBranch, bankAccountNumber, bankRoutingNumber, mobileBankingProvider,
                mobileBankingNumber, website, notes);
    }

    /** @param organizationId an organization the caller has already confirmed exists and is active */
    public static Supplier create(UUID organizationId, Code code, String name, String legalName,
                                  SupplierKind supplierKind, String nationalId, String bin,
                                  String tin, String tradeLicenseNo, String category,
                                  Integer paymentTermsDays, Integer leadTimeDays, boolean preferred,
                                  PreferredPaymentMethod preferredPaymentMethod, String bankName,
                                  String bankBranch, String bankAccountNumber,
                                  String bankRoutingNumber,
                                  MobileBankingProvider mobileBankingProvider,
                                  String mobileBankingNumber, String website, String notes) {
        return new Supplier(organizationId, code, name, legalName, supplierKind, nationalId, bin,
                tin, tradeLicenseNo, category, paymentTermsDays, leadTimeDays, preferred,
                preferredPaymentMethod, bankName, bankBranch, bankAccountNumber,
                bankRoutingNumber, mobileBankingProvider, mobileBankingNumber, website, notes);
    }

    /** Everything a supplier may change. {@code code} and {@code organizationId} are absent. */
    public void update(String name, String legalName, SupplierKind supplierKind,
                       String nationalId, String bin, String tin, String tradeLicenseNo,
                       String category, Integer paymentTermsDays, Integer leadTimeDays,
                       boolean preferred, PreferredPaymentMethod preferredPaymentMethod,
                       String bankName, String bankBranch, String bankAccountNumber,
                       String bankRoutingNumber, MobileBankingProvider mobileBankingProvider,
                       String mobileBankingNumber, String website, String notes) {
        requireActive();
        apply(name, legalName, supplierKind, nationalId, bin, tin, tradeLicenseNo, category,
                paymentTermsDays, leadTimeDays, preferred, preferredPaymentMethod, bankName,
                bankBranch, bankAccountNumber, bankRoutingNumber, mobileBankingProvider,
                mobileBankingNumber, website, notes);
    }

    private void apply(String name, String legalName, SupplierKind supplierKind,
                       String nationalId, String bin, String tin, String tradeLicenseNo,
                       String category, Integer paymentTermsDays, Integer leadTimeDays,
                       boolean preferred, PreferredPaymentMethod preferredPaymentMethod,
                       String bankName, String bankBranch, String bankAccountNumber,
                       String bankRoutingNumber, MobileBankingProvider mobileBankingProvider,
                       String mobileBankingNumber, String website, String notes) {
        this.name = Text.required(name, "name");
        this.legalName = Text.trimToNull(legalName);
        this.supplierKind = Objects.requireNonNull(supplierKind, "supplierKind");
        this.nationalId = Text.trimToNull(nationalId);
        this.bin = Text.trimToNull(bin);
        this.tin = Text.trimToNull(tin);
        this.tradeLicenseNo = Text.trimToNull(tradeLicenseNo);
        this.category = Text.trimToNull(category);
        this.paymentTermsDays = requireNotNegativeIfPresent(paymentTermsDays, "paymentTermsDays");
        this.leadTimeDays = requireNotNegativeIfPresent(leadTimeDays, "leadTimeDays");
        this.preferred = preferred;
        this.preferredPaymentMethod = preferredPaymentMethod;
        this.bankName = Text.trimToNull(bankName);
        this.bankBranch = Text.trimToNull(bankBranch);
        this.bankAccountNumber = Text.trimToNull(bankAccountNumber);
        this.bankRoutingNumber = Text.trimToNull(bankRoutingNumber);
        this.mobileBankingProvider = mobileBankingProvider;
        this.mobileBankingNumber = Text.trimToNull(mobileBankingNumber);
        this.website = Text.trimToNull(website);
        this.notes = Text.trimToNull(notes);
    }

    // Belt and braces with the database CHECK, same reasoning as Product's netWeight/reorderPoint
    // guards: the aggregate gives a clean domain error, the constraint catches any path that
    // bypasses it.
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

    public SupplierKind getSupplierKind() {
        return supplierKind;
    }

    public String getNationalId() {
        return nationalId;
    }

    public String getBin() {
        return bin;
    }

    public String getTin() {
        return tin;
    }

    public String getTradeLicenseNo() {
        return tradeLicenseNo;
    }

    public String getCategory() {
        return category;
    }

    public Integer getPaymentTermsDays() {
        return paymentTermsDays;
    }

    public Integer getLeadTimeDays() {
        return leadTimeDays;
    }

    public boolean isPreferred() {
        return preferred;
    }

    public PreferredPaymentMethod getPreferredPaymentMethod() {
        return preferredPaymentMethod;
    }

    public String getBankName() {
        return bankName;
    }

    public String getBankBranch() {
        return bankBranch;
    }

    public String getBankAccountNumber() {
        return bankAccountNumber;
    }

    public String getBankRoutingNumber() {
        return bankRoutingNumber;
    }

    public MobileBankingProvider getMobileBankingProvider() {
        return mobileBankingProvider;
    }

    public String getMobileBankingNumber() {
        return mobileBankingNumber;
    }

    public String getWebsite() {
        return website;
    }

    public String getNotes() {
        return notes;
    }

    @Override
    protected String describe() {
        return "supplier " + getCode();
    }
}
