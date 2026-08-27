package com.oakebase.organization;

import com.oakebase.organization.api.type.WarehouseType;
import com.oakebase.platform.api.error.CommonError;
import com.oakebase.platform.api.error.DomainException;
import com.oakebase.platform.api.error.Problem;
import com.oakebase.organization.internal.domain.Branch;
import com.oakebase.organization.internal.domain.Organization;
import com.oakebase.organization.internal.domain.Warehouse;
import com.oakebase.shared.Address;
import com.oakebase.shared.Code;
import com.oakebase.shared.LifecycleStatus;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.ZoneId;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Aggregate invariants, with no database and no Spring.
 *
 * <p>These run in the fast loop because the rules live in the aggregates, not in the services —
 * which is the practical payoff of rich aggregates: the business rules are testable in
 * milliseconds, and a service test never has to re-prove them.
 */
@DisplayName("organization aggregates")
class OrganizationRulesTest {

    private static final UUID SOME_ORG = UUID.randomUUID();
    private static final UUID SOME_BRANCH = UUID.randomUUID();
    private static final UUID SOME_WAREHOUSE_ORG = SOME_ORG;

    private static Organization anOrganization() {
        return Organization.create(Code.of("KFL"), "Your Company", "Your Company Ltd",
                "001234567-0101", "BDT", 7, "Asia/Dhaka");
    }

    private static Branch aBranch() {
        return Branch.create(SOME_ORG, Code.of("DHK"), "Dhaka Branch",
                Address.of("12 Gulshan Ave", "Dhaka", "Dhaka", "1212"), null, null);
    }

    private static Warehouse aWarehouse() {
        return Warehouse.create(SOME_WAREHOUSE_ORG, Code.of("WH1"), "Main Store",
                WarehouseType.MAIN, false);
    }

    @Nested
    @DisplayName("Organization")
    class OrganizationRules {

        @Test
        @DisplayName("starts active with its fiscal calendar set")
        void defaults() {
            Organization organization = anOrganization();

            assertThat(organization.getStatus()).isEqualTo(LifecycleStatus.ACTIVE);
            assertThat(organization.getFiscalYearStartMonth()).isEqualTo((short) 7);
            assertThat(organization.getTimezone()).isEqualTo(ZoneId.of("Asia/Dhaka"));
            assertThat(organization.getBaseCurrency()).isEqualTo("BDT");
        }

        @ParameterizedTest
        @ValueSource(ints = {0, 13, -1})
        @DisplayName("rejects a fiscal month outside 1-12")
        void rejectsBadFiscalMonth(int month) {
            assertThatThrownBy(() -> Organization.create(Code.of("X"), "n", null, null,
                    "BDT", month, "Asia/Dhaka"))
                    .hasMessageContaining("fiscalYearStartMonth");
        }

        @ParameterizedTest
        @ValueSource(strings = {"Asia/Nowhere", "GMT+25", "rubbish"})
        @DisplayName("rejects a timezone that is not a real IANA zone")
        void rejectsBadTimezone(String zone) {
            // Caught here rather than months later, when a period boundary is first computed.
            assertThatThrownBy(() -> Organization.create(Code.of("X"), "n", null, null,
                    "BDT", 7, zone))
                    .hasMessageContaining("timezone");
        }

        @ParameterizedTest
        @ValueSource(strings = {"BD", "BDTX", "12A"})
        @DisplayName("rejects a currency that is not ISO 4217 shaped")
        void rejectsBadCurrency(String currency) {
            assertThatThrownBy(() -> Organization.create(Code.of("X"), "n", null, null,
                    currency, 7, "Asia/Dhaka"))
                    .hasMessageContaining("baseCurrency");
        }

        @Test
        @DisplayName("has no way to change its code or its base currency")
        void immutableIdentityAndCurrency() {
            // update() takes neither. Enforcement is the absence of a parameter, not a check:
            // a code appears inside document numbers, and a currency reinterprets every posted
            // amount. Neither is an edit — both are a new set of books.
            Organization organization = anOrganization();
            organization.update("Renamed Co", null, null, 1, "UTC");

            assertThat(organization.getCode()).isEqualTo(Code.of("KFL"));
            assertThat(organization.getBaseCurrency()).isEqualTo("BDT");
            assertThat(organization.getName()).isEqualTo("Renamed Co");
        }
    }

    @Nested
    @DisplayName("lifecycle, shared by all three")
    class Lifecycle {

        @Test
        @DisplayName("archive then activate round-trips")
        void roundTrip() {
            Branch branch = aBranch();

            branch.archive();
            assertThat(branch.isActive()).isFalse();

            branch.activate();
            assertThat(branch.isActive()).isTrue();
        }

        @Test
        @DisplayName("archiving twice is a mistake, not a no-op")
        void doubleArchive() {
            Branch branch = aBranch();
            branch.archive();

            assertThatThrownBy(branch::archive)
                    .isInstanceOf(DomainException.class)
                    .hasMessageContaining("already archived")
                    .extracting(e -> ((DomainException) e).errorCode())
                    .isEqualTo(CommonError.ALREADY_ARCHIVED);
        }

        @Test
        @DisplayName("activating an active thing is a mistake too")
        void doubleActivate() {
            assertThatThrownBy(aBranch()::activate)
                    .isInstanceOf(DomainException.class)
                    .extracting(e -> ((DomainException) e).errorCode())
                    .isEqualTo(CommonError.ALREADY_ACTIVE);
        }

        @Test
        @DisplayName("archived master data is read-only")
        void archivedIsReadOnly() {
            Branch branch = aBranch();
            branch.archive();

            assertThatThrownBy(() -> branch.update("New Name", null, null, null))
                    .isInstanceOf(DomainException.class)
                    .extracting(e -> ((DomainException) e).problem())
                    .isEqualTo(Problem.CONFLICT);
        }

        @Test
        @DisplayName("error messages name the thing that failed")
        void messagesAreUseful() {
            Warehouse warehouse = aWarehouse();
            warehouse.archive();

            assertThatThrownBy(() -> warehouse.update("n", WarehouseType.MAIN, false))
                    .hasMessageContaining("warehouse WH1");
        }
    }

    @Nested
    @DisplayName("Branch")
    class BranchRules {

        @Test
        @DisplayName("requires an organization and a name")
        void required() {
            assertThatThrownBy(() -> Branch.create(null, Code.of("DHK"), "n", null, null, null))
                    .isInstanceOf(NullPointerException.class);
            assertThatThrownBy(() -> Branch.create(SOME_ORG, Code.of("DHK"), " ", null, null, null))
                    .hasMessageContaining("name");
        }

        @Test
        @DisplayName("a null address becomes empty, never null")
        void addressNeverNull() {
            assertThat(Branch.create(SOME_ORG, Code.of("DHK"), "n", null, null, null)
                    .getAddress().isEmpty()).isTrue();
        }

        @Test
        @DisplayName("blank contact details are stored as absent")
        void blankContactsAreNull() {
            Branch branch = Branch.create(SOME_ORG, Code.of("DHK"), "n", null, "  ", "");

            assertThat(branch.getPhone()).isNull();
            assertThat(branch.getEmail()).isNull();
        }
    }

    @Nested
    @DisplayName("Warehouse")
    class WarehouseRules {

        @Test
        @DisplayName("defaults to refusing negative stock")
        void defaultsToDenyNegative() {
            assertThat(aWarehouse().isAllowNegativeStock()).isFalse();
        }

        @Test
        @DisplayName("transit and quarantine stock is not sellable")
        void sellability() {
            assertThat(WarehouseType.MAIN.isSellable()).isTrue();
            assertThat(WarehouseType.RETAIL.isSellable()).isTrue();
            assertThat(WarehouseType.TRANSIT.isSellable()).isFalse();
            assertThat(WarehouseType.QUARANTINE.isSellable()).isFalse();
        }

        @Test
        @DisplayName("requires an organization and a type")
        void required() {
            assertThatThrownBy(() -> Warehouse.create(null, Code.of("WH1"), "n",
                    WarehouseType.MAIN, false)).isInstanceOf(NullPointerException.class);
            assertThatThrownBy(() -> Warehouse.create(SOME_WAREHOUSE_ORG, Code.of("WH1"), "n",
                    null, false)).isInstanceOf(NullPointerException.class);
        }

        @Test
        @DisplayName("belongs to an organization, and has no branch at all")
        void hasNoBranch() {
            // Not a nullable branch: the relationship does not exist, so neither does the field.
            // A central distribution centre and a shop back-room are both simply company assets.
            assertThat(aWarehouse().getOrganizationId()).isEqualTo(SOME_WAREHOUSE_ORG);
            assertThat(Warehouse.class.getDeclaredFields())
                    .extracting(java.lang.reflect.Field::getName)
                    .doesNotContain("branchId");
        }
    }
}
