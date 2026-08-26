package com.oakebase.platform.api.jpa;

import com.oakebase.shared.Code;
import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;

/**
 * Maps {@link Code} to a plain {@code varchar} column.
 *
 * <p>{@code autoApply} means no entity has to annotate its code field, and no entity can forget to.
 * The column stays a readable string, so SQL and reports are unaffected by the wrapper type.
 */
@Converter(autoApply = true)
public class CodeConverter implements AttributeConverter<Code, String> {

    @Override
    public String convertToDatabaseColumn(Code code) {
        return code == null ? null : code.value();
    }

    @Override
    public Code convertToEntityAttribute(String value) {
        return value == null ? null : new Code(value);
    }
}
