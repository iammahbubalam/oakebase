package com.oakebase.support;

import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.oakebase.platform.api.settings.SettingDefinition;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;

/**
 * Every setting a module declared as a constant, found by scanning production classes (core plan 42). The same idea as
 * the permission and error catalogs, which scan enums: a setting added anywhere is seen here with no list to update.
 * Test-only settings are not included - the scan imports production classes only.
 */
public final class DeclaredSettings {

    private static final String ROOT = "com.oakebase";

    private static final JavaClasses CLASSES = new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
            .importPackages(ROOT);

    private DeclaredSettings() {
    }

    /** A constant and the class that declares it. */
    public record Declared(SettingDefinition<?> definition, String declaringClass) {
        /** The module package: {@code com.oakebase.<module>.internal...}. */
        public String module() {
            String rest = declaringClass.substring(ROOT.length() + 1);
            return rest.substring(0, rest.indexOf('.'));
        }
    }

    public static List<Declared> all() {
        List<Declared> found = new ArrayList<>();
        for (JavaClass type : CLASSES) {
            for (Field field : type.reflect().getDeclaredFields()) {
                if (Modifier.isStatic(field.getModifiers()) && SettingDefinition.class.isAssignableFrom(field.getType())) {
                    try {
                        field.setAccessible(true);
                        found.add(new Declared((SettingDefinition<?>) field.get(null), type.getName()));
                    } catch (ReflectiveOperationException e) {
                        throw new IllegalStateException("cannot read " + type.getName() + "." + field.getName(), e);
                    }
                }
            }
        }
        return found;
    }
}
