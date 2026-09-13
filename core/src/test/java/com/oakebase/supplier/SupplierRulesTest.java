package com.oakebase.supplier;

import com.oakebase.platform.api.error.CommonError;
import com.oakebase.platform.api.error.DomainException;
import com.oakebase.shared.Address;
import com.oakebase.shared.AddressType;
import com.oakebase.shared.Code;
import com.oakebase.supplier.api.type.MobileBankingProvider;
import com.oakebase.supplier.api.type.PreferredPaymentMethod;
import com.oakebase.supplier.api.type.SupplierKind;
import com.oakebase.supplier.internal.domain.Supplier;
import com.oakebase.supplier.internal.domain.SupplierAddress;
import com.oakebase.supplier.internal.domain.SupplierContact;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Aggregate invariants, with no database and no Spring — see {@code CatalogRulesTest} for why this
 * is the fast loop. Cross-aggregate checks (organization exists and is active, code/BIN uniqueness)
 * need a repository and live in {@code SupplierApiIT} instead.
 */
@DisplayName("supplier aggregates")
class SupplierRulesTest {

    private static final UUID SOME_ORG = UUID.randomUUID();

    private static Supplier aSupplier(SupplierKind kind, String nationalId, String bin,
                                      Integer paymentTermsDays, Integer leadTimeDays) {
        return Supplier.create(SOME_ORG, Code.of("AGRO1"), "Agro Traders", null, kind, nationalId,
                bin, null, null, null, paymentTermsDays, leadTimeDays, false, null, null, null,
                null, null, null, null, null, null);
    }

    @Nested
    @DisplayName("Supplier")
    class SupplierRules {

        @Test
        @DisplayName("requires an organization, a name and a kind")
        void required() {
            assertThatThrownBy(() -> Supplier.create(null, Code.of("S1"), "n", null,
                    SupplierKind.COMPANY, null, null, null, null, null, null, null, false, null,
                    null, null, null, null, null, null, null, null))
                    .isInstanceOf(NullPointerException.class);

            assertThatThrownBy(() -> Supplier.create(SOME_ORG, Code.of("S1"), " ", null,
                    SupplierKind.COMPANY, null, null, null, null, null, null, null, false, null,
                    null, null, null, null, null, null, null, null))
                    .hasMessageContaining("name");

            assertThatThrownBy(() -> Supplier.create(SOME_ORG, Code.of("S1"), "n", null, null,
                    null, null, null, null, null, null, null, false, null, null, null, null,
                    null, null, null, null, null))
                    .isInstanceOf(NullPointerException.class)
                    .hasMessageContaining("supplierKind");
        }

        @Test
        @DisplayName("payment terms and lead time must not be negative, but zero is fine")
        void nonNegativeTerms() {
            assertThatThrownBy(() -> aSupplier(SupplierKind.COMPANY, null, null, -1, null))
                    .isInstanceOf(DomainException.class)
                    .extracting(e -> ((DomainException) e).errorCode())
                    .isEqualTo(CommonError.VALIDATION_FAILED);

            assertThatThrownBy(() -> aSupplier(SupplierKind.COMPANY, null, null, null, -1))
                    .isInstanceOf(DomainException.class)
                    .extracting(e -> ((DomainException) e).errorCode())
                    .isEqualTo(CommonError.VALIDATION_FAILED);

            Supplier supplier = aSupplier(SupplierKind.COMPANY, null, null, 0, 0);
            assertThat(supplier.getPaymentTermsDays()).isZero();
            assertThat(supplier.getLeadTimeDays()).isZero();
        }

        @Test
        @DisplayName("archived is read-only, same as every other master-data entity")
        void archivedIsReadOnly() {
            Supplier supplier = aSupplier(SupplierKind.COMPANY, null, "001234567-0202", 30, 5);
            supplier.archive();

            assertThatThrownBy(() -> supplier.update("New name", null, SupplierKind.COMPANY, null,
                    "001234567-0202", null, null, null, 30, 5, false, null, null, null, null,
                    null, null, null, null, null))
                    .isInstanceOf(DomainException.class)
                    .extracting(e -> ((DomainException) e).errorCode())
                    .isEqualTo(CommonError.ARCHIVED);
        }

        @Test
        @DisplayName("an individual with an NID and no BIN round-trips — the identity fields are "
                + "never cross-validated against supplierKind")
        void individualWithNidNoBin() {
            Supplier supplier = aSupplier(SupplierKind.INDIVIDUAL, "1990123456789", null, 1, null);
            assertThat(supplier.getSupplierKind()).isEqualTo(SupplierKind.INDIVIDUAL);
            assertThat(supplier.getNationalId()).isEqualTo("1990123456789");
            assertThat(supplier.getBin()).isNull();
        }

        @Test
        @DisplayName("a company with a BIN and no NID round-trips — same non-correlation, other way")
        void companyWithBinNoNid() {
            Supplier supplier = aSupplier(SupplierKind.COMPANY, null, "001234567-0202", 30, 5);
            assertThat(supplier.getSupplierKind()).isEqualTo(SupplierKind.COMPANY);
            assertThat(supplier.getBin()).isEqualTo("001234567-0202");
            assertThat(supplier.getNationalId()).isNull();
        }

        @Test
        @DisplayName("settlement details round-trip exactly as given")
        void settlementDetails() {
            Supplier supplier = Supplier.create(SOME_ORG, Code.of("FARMER1"), "Abdul Karim", null,
                    SupplierKind.INDIVIDUAL, "1990123456789", null, null, null, "Raw Milk", null,
                    1, true, PreferredPaymentMethod.MOBILE_BANKING, null, null, null, null,
                    MobileBankingProvider.BKASH, "01712345678", null, null);

            assertThat(supplier.isPreferred()).isTrue();
            assertThat(supplier.getPreferredPaymentMethod())
                    .isEqualTo(PreferredPaymentMethod.MOBILE_BANKING);
            assertThat(supplier.getMobileBankingProvider()).isEqualTo(MobileBankingProvider.BKASH);
            assertThat(supplier.getMobileBankingNumber()).isEqualTo("01712345678");
        }

        @Test
        @DisplayName("a blank legal name is stored as absent")
        void blankLegalNameIsNull() {
            Supplier supplier = Supplier.create(SOME_ORG, Code.of("S1"), "n", "  ",
                    SupplierKind.COMPANY, null, null, null, null, null, null, null, false, null,
                    null, null, null, null, null, null, null, null);
            assertThat(supplier.getLegalName()).isNull();
        }
    }

    @Nested
    @DisplayName("SupplierAddress")
    class SupplierAddressRules {

        private static final UUID SUPPLIER = UUID.randomUUID();

        @Test
        @DisplayName("requires a supplier and an address type")
        void required() {
            assertThatThrownBy(() -> SupplierAddress.create(null, AddressType.REGISTERED,
                    Address.empty(), false))
                    .isInstanceOf(NullPointerException.class);
            assertThatThrownBy(() -> SupplierAddress.create(SUPPLIER, null, Address.empty(), false))
                    .isInstanceOf(NullPointerException.class);
        }

        @Test
        @DisplayName("a null address is stored as empty, never null")
        void nullAddressBecomesEmpty() {
            SupplierAddress address = SupplierAddress.create(SUPPLIER, AddressType.OTHER, null, false);
            assertThat(address.getAddress()).isNotNull();
            assertThat(address.getAddress().isEmpty()).isTrue();
        }

        @Test
        @DisplayName("update replaces the type, address and default flag")
        void update() {
            SupplierAddress address =
                    SupplierAddress.create(SUPPLIER, AddressType.REGISTERED, Address.empty(), false);

            Address newAddress = Address.of("House 12", "Dhaka", "Dhaka", "1212");
            address.update(AddressType.SHIPPING, newAddress, true);

            assertThat(address.getAddressType()).isEqualTo(AddressType.SHIPPING);
            assertThat(address.getAddress()).isEqualTo(newAddress);
            assertThat(address.isDefault()).isTrue();
        }
    }

    @Nested
    @DisplayName("SupplierContact")
    class SupplierContactRules {

        private static final UUID SUPPLIER = UUID.randomUUID();

        @Test
        @DisplayName("requires a supplier and a name")
        void required() {
            assertThatThrownBy(() -> SupplierContact.create(null, "n", null, null, null, false))
                    .isInstanceOf(NullPointerException.class);
            assertThatThrownBy(() -> SupplierContact.create(SUPPLIER, " ", null, null, null, false))
                    .hasMessageContaining("name");
        }

        @Test
        @DisplayName("update replaces every field")
        void update() {
            SupplierContact contact =
                    SupplierContact.create(SUPPLIER, "Karim", null, null, null, false);

            contact.update("Karim Uddin", "Farm Owner", "01712345678", "karim@example.com", true);

            assertThat(contact.getName()).isEqualTo("Karim Uddin");
            assertThat(contact.getDesignation()).isEqualTo("Farm Owner");
            assertThat(contact.getPhone()).isEqualTo("01712345678");
            assertThat(contact.getEmail()).isEqualTo("karim@example.com");
            assertThat(contact.isPrimary()).isTrue();
        }
    }
}
