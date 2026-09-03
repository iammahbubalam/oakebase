package com.oakebase.catalog.internal.domain;

import com.oakebase.platform.api.jpa.LifecycleEntity;
import com.oakebase.shared.Code;
import com.oakebase.shared.Text;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

/**
 * A unit of measure — kilogram, litre, piece. Global: a kilogram means the same thing regardless
 * of which organization is stocking it, so unlike {@code Category} or {@code Product} this carries
 * no {@code organizationId}. See plan 05's "Why, and what's already decided".
 *
 * <p>Closer to a value than an aggregate — its only invariant is a globally-unique {@link Code},
 * which {@link LifecycleEntity} already enforces by construction.
 */
@Entity
@Table(name = "uom", schema = "catalog")
public class Uom extends LifecycleEntity {

    @Column(name = "name", nullable = false, length = 50)
    private String name;

    protected Uom() {
    }

    private Uom(Code code, String name) {
        super(code);
        apply(name);
    }

    public static Uom create(Code code, String name) {
        return new Uom(code, name);
    }

    public void update(String name) {
        requireActive();
        apply(name);
    }

    private void apply(String name) {
        this.name = Text.required(name, "name");
    }

    public String getName() {
        return name;
    }

    @Override
    protected String describe() {
        return "unit of measure " + getCode();
    }
}
