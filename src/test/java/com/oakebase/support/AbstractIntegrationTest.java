package com.oakebase.support;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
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

    protected static final PostgreSQLContainer<?> POSTGRES;

    static {
        POSTGRES = new PostgreSQLContainer<>(DockerImageName.parse("postgres:18"))
                .withDatabaseName("oakebase")
                .withUsername("oakebase")
                .withPassword("oakebase")
                .withReuse(true);
        POSTGRES.start();
    }

    @DynamicPropertySource
    static void datasourceProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);

        // The application refuses to start without a signing key, in every profile — so the suite
        // supplies one it generated itself. No key is checked in and none is read from the
        // environment, which is what keeps `mvn verify` runnable on a clean machine.
        registry.add("oakebase.security.jwt.private-key", TestKeys::privateKeyPem);
    }
}
