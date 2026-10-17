package com.oakebase.support;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * Base class for every test that touches the database.
 *
 * <p>Real PostgreSQL, never H2 — the things this system depends on cannot be tested on a
 * substitute: {@code SELECT ... FOR UPDATE SKIP LOCKED}, deferred constraints, row-level triggers,
 * {@code jsonb}, and the append-only guard.
 *
 * <p>The container is a JVM-wide singleton started once and never stopped; Ryuk reaps it when the
 * JVM exits. Starting a container per test class would dominate the suite's runtime.
 */
@SpringBootTest
public abstract class AbstractIntegrationTest {

    protected static final PostgreSQLContainer POSTGRES = startSharedContainer();

    /**
     * Starts the one container the whole suite shares, and deliberately never closes it.
     *
     * <p>{@code @SuppressWarnings("resource")} is the honest annotation here rather than a
     * try-with-resources: closing this would stop the container the next test class is about to
     * use, and starting one per class would dominate the suite's runtime. Ryuk — Testcontainers'
     * reaper sidecar — removes it when the JVM exits, so it is reclaimed without being closed here.
     *
     * <p>The suppression is on a method rather than the field because the warning is raised where
     * the container is constructed, and a static initializer block cannot carry an annotation.
     */
    @SuppressWarnings("resource")
    private static PostgreSQLContainer startSharedContainer() {
        PostgreSQLContainer container =
                new PostgreSQLContainer(DockerImageName.parse("postgres:18"))
                        .withDatabaseName("oakebase")
                        .withUsername("oakebase")
                        .withPassword("oakebase")
                        .withReuse(true);
        container.start();
        return container;
    }

    @DynamicPropertySource
    static void datasourceProperties(DynamicPropertyRegistry registry) {
        // The tests that read the OpenAPI document (OpenApiTruthIT, OpenApiContractIT) need it served; no profile
        // serves it (it is dev-only, core plan 33), so the test base turns it on.
        registry.add("springdoc.api-docs.enabled", () -> "true");
        registry.add("springdoc.swagger-ui.enabled", () -> "true");
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);

        // The application refuses to start without a signing key, in every profile — so the suite
        // supplies one it generated itself. No key is checked in and none is read from the
        // environment, which is what keeps `mvn verify` runnable on a clean machine.
        registry.add("oakebase.security.jwt.private-key", TestKeys::privateKeyPem);

        // Every MockMvc request arrives from the same address, so the production rate limit would
        // trip partway through an unrelated class and fail it for a reason it does not assert.
        // AuthRateLimitIT lowers it again from its own @DynamicPropertySource, which runs after
        // this one — @TestPropertySource cannot, because a dynamic source outranks it.
        registry.add("oakebase.security.auth-rate-limit", () -> 100_000);
    }
}
