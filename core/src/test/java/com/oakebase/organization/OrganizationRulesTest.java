package com.oakebase.organization;

import com.oakebase.organization.internal.domain.Organization;
import com.oakebase.shared.Code;
import com.oakebase.shared.LifecycleStatus;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.ZoneId;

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

    private static Organization anOrganization() {
        return Organization.create(Code.of("KFL"), "Your Company", "Your Company Ltd",
                "001234567-0101", "BDT", 7, "Asia/Dhaka");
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
}
