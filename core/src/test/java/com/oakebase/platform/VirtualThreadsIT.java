package com.oakebase.platform;

import com.oakebase.platform.api.security.PrincipalType;
import com.oakebase.platform.api.security.TokenIssuer;
import com.oakebase.support.AbstractIntegrationTest;
import com.oakebase.support.TestIdentities;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.client.RestClient;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Proves requests are actually served on virtual threads.
 *
 * <p>{@code spring.threads.virtual.enabled: true} is one line of YAML, and a typo in it fails
 * silently — the application starts, serves traffic on platform threads, and nothing anywhere
 * says so. This asserts the property had the effect it claims.
 *
 * <p>Needs a real server on a real port: {@code MockMvc} invokes the controller directly on the
 * calling thread, so it could not tell the difference.
 *
 * <p>The probe endpoint lives in test sources. Adding one to production code to report thread
 * internals would be a permanent hole for the sake of a test.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@DisplayName("virtual threads")
class VirtualThreadsIT extends AbstractIntegrationTest {

    @LocalServerPort
    private int port;

    @Autowired
    private ProbeController probe;

    @Autowired
    private TokenIssuer tokens;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    @DisplayName("HTTP requests are served on a virtual thread")
    void requestsRunOnVirtualThreads() {
        // The chain denies by default, and this probe is a real HTTP request rather than a
        // MockMvc call, so it needs a real token like any other caller.
        String bearer = "Bearer " + tokens.issue(PrincipalType.STAFF, TestIdentities.superAdmin(jdbc));

        String threadReport = RestClient.create()
                .get()
                .uri("http://localhost:" + port + "/__test__/thread")
                .header(HttpHeaders.AUTHORIZATION, bearer)
                .retrieve()
                .body(String.class);

        assertThat(threadReport)
                .as("requests are on platform threads — spring.threads.virtual.enabled did not "
                        + "take effect. Check the property name; a typo fails silently.")
                .startsWith("virtual=true");
    }

    @Test
    @DisplayName("the probe itself is honest about what it measures")
    void probeReportsTheCallingThread() {
        // Called directly, not over HTTP, so this runs on the JUnit thread — a platform thread.
        // If this also said virtual=true the probe would be reporting a constant, and the test
        // above would prove nothing.
        assertThat(probe.thread()).startsWith("virtual=false");
    }

    @RestController
    static class ProbeController {

        @GetMapping("/__test__/thread")
        String thread() {
            Thread current = Thread.currentThread();
            return "virtual=" + current.isVirtual() + " name=" + current.getName();
        }
    }

    @TestConfiguration
    static class ProbeConfiguration {

        @Bean
        ProbeController probeController() {
            return new ProbeController();
        }
    }
}
