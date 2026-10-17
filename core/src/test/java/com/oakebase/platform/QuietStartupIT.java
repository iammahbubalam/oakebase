package com.oakebase.platform;

import com.oakebase.inventory.internal.web.request.OpenTransferRequest;
import com.oakebase.inventory.internal.web.request.TransferLineItemRequest;
import com.oakebase.support.AbstractIntegrationTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.security.core.userdetails.UserDetailsService;
import jakarta.validation.Validator;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Log noise (core plan 34 E). Two things a reader once had to learn to ignore: Spring Boot's generated in-memory user
 * ("Using generated security password" - nothing authenticates against it) and Hibernate Validator's deprecation of
 * {@code @Valid} placed on a container instead of its element type.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@DisplayName("quiet startup")
class QuietStartupIT extends AbstractIntegrationTest {

    @Autowired
    private ApplicationContext context;

    @Autowired
    private Validator validator;

    @Test
    @DisplayName("Spring Boot's default in-memory user does not exist")
    void noGeneratedUser() {
        assertThat(context.getBeanNamesForType(UserDetailsService.class)).isEmpty();
    }

    @Test
    @DisplayName("a bad line inside a list is still reported, with @Valid on the element type")
    void listElementsAreStillValidated() {
        UUID place = UUID.randomUUID();
        var badLine = new TransferLineItemRequest(null, null, new BigDecimal("-1"));
        var request = new OpenTransferRequest(OpenTransferRequest.Mode.SEND, place, UUID.randomUUID(), null, null,
                List.of(badLine));

        assertThat(validator.validate(request))
                .extracting(v -> v.getPropertyPath().toString())
                .contains("lines[0].productId", "lines[0].quantity");
    }
}
