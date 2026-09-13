package com.oakebase.catalog.internal.domain;

import com.oakebase.platform.api.error.CommonError;
import com.oakebase.platform.api.error.DomainException;
import com.oakebase.platform.api.jpa.LifecycleEntity;
import com.oakebase.shared.Code;
import com.oakebase.shared.Text;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.util.Objects;
import java.util.UUID;

/**
 * A VAT rate — NBR sets one for everyone, regardless of which organization is selling, so this is
 * global like {@link Uom}. See plan 05's "Why, and what's already decided".
 *
 * <p>{@code inputAccountId}/{@code outputAccountId} are plain {@code uuid}, no FK: {@code accounting}
 * does not exist yet, and never gets a cross-module foreign key once it does (rule 4). Left
 * unvalidated for the same reason {@code Product.taxCodeId} eventually will be — this module has no
 * way to ask {@code accounting} whether an id is a real, postable account until that module
 * publishes a query to ask.
 */
@Entity
@Table(name = "tax_code", schema = "catalog")
public class TaxCode extends LifecycleEntity {

    @Column(name = "name", nullable = false, length = 100)
    private String name;

    @Column(name = "rate", nullable = false, precision = 5, scale = 2)
    private BigDecimal rate;

    @Column(name = "price_inclusive", nullable = false)
    private boolean priceInclusive;

    @Column(name = "input_account_id")
    private UUID inputAccountId;

    @Column(name = "output_account_id")
    private UUID outputAccountId;

    protected TaxCode() {
    }

    private TaxCode(Code code, String name, BigDecimal rate, boolean priceInclusive,
                    UUID inputAccountId, UUID outputAccountId) {
        super(code);
        apply(name, rate, priceInclusive, inputAccountId, outputAccountId);
    }

    public static TaxCode create(Code code, String name, BigDecimal rate, boolean priceInclusive,
                                 UUID inputAccountId, UUID outputAccountId) {
        return new TaxCode(code, name, rate, priceInclusive, inputAccountId, outputAccountId);
    }

    public void update(String name, BigDecimal rate, boolean priceInclusive,
                       UUID inputAccountId, UUID outputAccountId) {
        requireActive();
        apply(name, rate, priceInclusive, inputAccountId, outputAccountId);
    }

    private void apply(String name, BigDecimal rate, boolean priceInclusive,
                       UUID inputAccountId, UUID outputAccountId) {
        this.name = Text.required(name, "name");
        this.rate = requireSaneRate(rate);
        this.priceInclusive = priceInclusive;
        this.inputAccountId = inputAccountId;
        this.outputAccountId = outputAccountId;
    }

    // Belt and braces with the database CHECK, same reasoning as the balance invariant (spec §9.3):
    // the aggregate gives a clean domain error, the constraint catches any path that bypasses it.
    private BigDecimal requireSaneRate(BigDecimal rate) {
        Objects.requireNonNull(rate, "rate");
        if (rate.compareTo(BigDecimal.ZERO) < 0 || rate.compareTo(new BigDecimal("100")) > 0) {
            throw new DomainException(CommonError.VALIDATION_FAILED,
                    "tax rate must be between 0 and 100, was " + rate);
        }
        return rate;
    }

    public String getName() {
        return name;
    }

    public BigDecimal getRate() {
        return rate;
    }

    public boolean isPriceInclusive() {
        return priceInclusive;
    }

    public UUID getInputAccountId() {
        return inputAccountId;
    }

    public UUID getOutputAccountId() {
        return outputAccountId;
    }

    @Override
    protected String describe() {
        return "tax code " + getCode();
    }
}
