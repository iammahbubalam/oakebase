package com.oakebase.customer;

import com.oakebase.customer.api.type.CustomerSource;
import com.oakebase.customer.api.type.CustomerStage;
import com.oakebase.customer.api.type.InteractionType;
import com.oakebase.customer.internal.domain.Customer;
import com.oakebase.customer.internal.domain.CustomerAddress;
import com.oakebase.customer.internal.domain.CustomerContact;
import com.oakebase.customer.internal.domain.CustomerInteraction;
import com.oakebase.customer.internal.error.CustomerError;
import com.oakebase.platform.api.error.CommonError;
import com.oakebase.platform.api.error.DomainException;
import com.oakebase.shared.Address;
import com.oakebase.shared.AddressType;
import com.oakebase.shared.Code;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Aggregate invariants, with no database and no Spring — see {@code SupplierRulesTest} for why
 * this is the fast loop. Cross-aggregate checks (organization active, code/BIN/external-reference
 * uniqueness) need a repository and live in {@code CustomerApiIT} instead.
 */
@DisplayName("customer aggregates")
class CustomerRulesTest {

    private static final UUID SOME_ORG = UUID.randomUUID();

    private static Customer aCustomer(CustomerStage stage, BigDecimal creditLimit,
                                      Integer paymentTermsDays) {
        return Customer.create(SOME_ORG, Code.of("CUST1"), "Rahim General Store", null, null,
                stage, CustomerSource.MANUAL, null, null, null, null, null, creditLimit, paymentTermsDays,
                null);
    }

    @Nested
    @DisplayName("Customer")
    class CustomerRules {

        @Test
        @DisplayName("requires an organization, a name, a stage and a source")
        void required() {
            assertThatThrownBy(() -> Customer.create(null, Code.of("C1"), "n", null, null,
                    CustomerStage.LEAD, CustomerSource.MANUAL, null, null, null, null, null, null, null, null))
                    .isInstanceOf(NullPointerException.class);

            assertThatThrownBy(() -> Customer.create(SOME_ORG, Code.of("C1"), " ", null, null,
                    CustomerStage.LEAD, CustomerSource.MANUAL, null, null, null, null, null, null, null, null))
                    .hasMessageContaining("name");

            assertThatThrownBy(() -> Customer.create(SOME_ORG, Code.of("C1"), "n", null, null,
                    null, CustomerSource.MANUAL, null, null, null, null, null, null, null, null))
                    .isInstanceOf(NullPointerException.class)
                    .hasMessageContaining("stage");

            assertThatThrownBy(() -> Customer.create(SOME_ORG, Code.of("C1"), "n", null, null,
                    CustomerStage.LEAD, null, null, null, null, null, null, null, null, null))
                    .isInstanceOf(NullPointerException.class)
                    .hasMessageContaining("source");
        }

        @Test
        @DisplayName("a fresh lead starts with no convertedAt")
        void freshLeadNotConverted() {
            Customer customer = aCustomer(CustomerStage.LEAD, null, null);
            assertThat(customer.getStage()).isEqualTo(CustomerStage.LEAD);
            assertThat(customer.getConvertedAt()).isNull();
        }

        @Test
        @DisplayName("created directly at CUSTOMER stage is converted immediately")
        void createdDirectlyAsCustomerIsConvertedImmediately() {
            Customer customer = aCustomer(CustomerStage.CUSTOMER, null, null);
            assertThat(customer.getStage()).isEqualTo(CustomerStage.CUSTOMER);
            assertThat(customer.getConvertedAt()).isNotNull();
        }

        @Test
        @DisplayName("qualify: LEAD -> PROSPECT, refused from anywhere else")
        void qualify() {
            Customer lead = aCustomer(CustomerStage.LEAD, null, null);
            lead.qualify();
            assertThat(lead.getStage()).isEqualTo(CustomerStage.PROSPECT);

            Customer prospect = aCustomer(CustomerStage.PROSPECT, null, null);
            assertThatThrownBy(prospect::qualify)
                    .isInstanceOf(DomainException.class)
                    .extracting(e -> ((DomainException) e).errorCode())
                    .isEqualTo(CustomerError.INVALID_STAGE_TRANSITION);
        }

        @Test
        @DisplayName("convert: succeeds from LEAD, PROSPECT and INACTIVE, sets convertedAt")
        void convertFromEachLegalStage() {
            for (CustomerStage from : new CustomerStage[] {
                    CustomerStage.LEAD, CustomerStage.PROSPECT, CustomerStage.INACTIVE}) {
                Customer customer = aCustomer(from, null, null);
                customer.convert();
                assertThat(customer.getStage()).isEqualTo(CustomerStage.CUSTOMER);
                assertThat(customer.getConvertedAt()).isNotNull();
            }
        }

        @Test
        @DisplayName("convert is a no-op from CUSTOMER, and never moves the original convertedAt")
        void convertIsIdempotentAndPreservesFirstConversionTime() throws InterruptedException {
            Customer customer = aCustomer(CustomerStage.LEAD, null, null);
            customer.convert();
            Instant firstConversion = customer.getConvertedAt();

            Thread.sleep(5);
            customer.deactivate();
            customer.convert();

            assertThat(customer.getStage()).isEqualTo(CustomerStage.CUSTOMER);
            assertThat(customer.getConvertedAt()).isEqualTo(firstConversion);
        }

        @Test
        @DisplayName("deactivate: succeeds from every stage, including a no-op from INACTIVE")
        void deactivateFromEveryStage() {
            for (CustomerStage from : CustomerStage.values()) {
                Customer customer = aCustomer(from, null, null);
                customer.deactivate();
                assertThat(customer.getStage()).isEqualTo(CustomerStage.INACTIVE);
            }
        }

        @Test
        @DisplayName("reactivate: INACTIVE -> LEAD, refused from anywhere else")
        void reactivate() {
            Customer inactive = aCustomer(CustomerStage.INACTIVE, null, null);
            inactive.reactivate();
            assertThat(inactive.getStage()).isEqualTo(CustomerStage.LEAD);

            Customer lead = aCustomer(CustomerStage.LEAD, null, null);
            assertThatThrownBy(lead::reactivate)
                    .isInstanceOf(DomainException.class)
                    .extracting(e -> ((DomainException) e).errorCode())
                    .isEqualTo(CustomerError.INVALID_STAGE_TRANSITION);
        }

        @Test
        @DisplayName("credit limit and payment terms must not be negative, but zero is fine")
        void nonNegativeTerms() {
            assertThatThrownBy(() -> aCustomer(CustomerStage.LEAD, new BigDecimal("-1"), null))
                    .isInstanceOf(DomainException.class)
                    .extracting(e -> ((DomainException) e).errorCode())
                    .isEqualTo(CommonError.VALIDATION_FAILED);

            assertThatThrownBy(() -> aCustomer(CustomerStage.LEAD, null, -1))
                    .isInstanceOf(DomainException.class)
                    .extracting(e -> ((DomainException) e).errorCode())
                    .isEqualTo(CommonError.VALIDATION_FAILED);

            Customer customer = aCustomer(CustomerStage.LEAD, BigDecimal.ZERO, 0);
            assertThat(customer.getCreditLimit()).isEqualByComparingTo("0");
            assertThat(customer.getPaymentTermsDays()).isZero();
        }

        @Test
        @DisplayName("archived is read-only, same as every other master-data entity")
        void archivedIsReadOnly() {
            Customer customer = aCustomer(CustomerStage.LEAD, null, null);
            customer.archive();

            assertThatThrownBy(() -> customer.update("New name", null, null,
                    CustomerSource.MANUAL, null, null, null, null, null, null, null, null))
                    .isInstanceOf(DomainException.class)
                    .extracting(e -> ((DomainException) e).errorCode())
                    .isEqualTo(CommonError.ARCHIVED);

            assertThatThrownBy(customer::qualify)
                    .isInstanceOf(DomainException.class)
                    .extracting(e -> ((DomainException) e).errorCode())
                    .isEqualTo(CommonError.ARCHIVED);
        }
    }

    @Nested
    @DisplayName("CustomerAddress")
    class CustomerAddressRules {

        private static final UUID CUSTOMER = UUID.randomUUID();

        @Test
        @DisplayName("requires a customer and an address type")
        void required() {
            assertThatThrownBy(() -> CustomerAddress.create(null, AddressType.REGISTERED,
                    Address.empty(), false))
                    .isInstanceOf(NullPointerException.class);
            assertThatThrownBy(() -> CustomerAddress.create(CUSTOMER, null, Address.empty(), false))
                    .isInstanceOf(NullPointerException.class);
        }

        @Test
        @DisplayName("a null address is stored as empty, never null")
        void nullAddressBecomesEmpty() {
            CustomerAddress address = CustomerAddress.create(CUSTOMER, AddressType.OTHER, null, false);
            assertThat(address.getAddress().isEmpty()).isTrue();
        }
    }

    @Nested
    @DisplayName("CustomerContact")
    class CustomerContactRules {

        private static final UUID CUSTOMER = UUID.randomUUID();

        @Test
        @DisplayName("requires a customer and a name")
        void required() {
            assertThatThrownBy(() -> CustomerContact.create(null, "n", null, null, null, false))
                    .isInstanceOf(NullPointerException.class);
            assertThatThrownBy(() -> CustomerContact.create(CUSTOMER, " ", null, null, null, false))
                    .hasMessageContaining("name");
        }
    }

    @Nested
    @DisplayName("CustomerInteraction")
    class CustomerInteractionRules {

        private static final UUID CUSTOMER = UUID.randomUUID();

        @Test
        @DisplayName("requires a customer, a type and when it happened")
        void required() {
            assertThatThrownBy(() -> CustomerInteraction.create(null, InteractionType.VISIT,
                    Instant.now(), null))
                    .isInstanceOf(NullPointerException.class);
            assertThatThrownBy(() -> CustomerInteraction.create(CUSTOMER, null, Instant.now(), null))
                    .isInstanceOf(NullPointerException.class)
                    .hasMessageContaining("interactionType");
            assertThatThrownBy(() -> CustomerInteraction.create(CUSTOMER, InteractionType.VISIT,
                    null, null))
                    .isInstanceOf(NullPointerException.class)
                    .hasMessageContaining("occurredAt");
        }

        @Test
        @DisplayName("occurredAt is never defaulted to now — a visit is often logged after the fact")
        void occurredAtIsWhateverTheCallerStates() {
            Instant yesterday = Instant.now().minusSeconds(86_400);
            CustomerInteraction interaction =
                    CustomerInteraction.create(CUSTOMER, InteractionType.VISIT, yesterday, "notes");
            assertThat(interaction.getOccurredAt()).isEqualTo(yesterday);
        }
    }
}
