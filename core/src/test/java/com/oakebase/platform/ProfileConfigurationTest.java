package com.oakebase.platform;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.PropertySource;
import org.springframework.core.io.ClassPathResource;

import java.io.IOException;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * What each profile's configuration files say, without starting anything (core plan 33): the API document and the Swagger
 * UI list every endpoint, and their paths are open to unauthenticated callers (the web's type generation reads them), so
 * they must be served by the {@code dev} profile and by nothing else. Reads the effective value the way Spring resolves it:
 * the base file, then the profile's file on top.
 */
@DisplayName("profile configuration")
class ProfileConfigurationTest {

    private static Object effective(String key, String profile) throws IOException {
        Object value = read("application.yaml", key);
        if (profile != null) {
            Object override = read("application-" + profile + ".yaml", key);
            if (override != null) {
                value = override;
            }
        }
        return value;
    }

    private static Object read(String file, String key) throws IOException {
        List<PropertySource<?>> sources = new YamlPropertySourceLoader().load(file, new ClassPathResource(file));
        for (PropertySource<?> source : sources) {
            Object value = source.getProperty(key);
            if (value != null) {
                return value;
            }
        }
        return null;
    }

    @Test
    @DisplayName("the API document and the Swagger UI are off by default, off in production, and on in dev only")
    void apiDocsAreDevOnly() throws IOException {
        for (String key : new String[] {"springdoc.api-docs.enabled", "springdoc.swagger-ui.enabled"}) {
            assertThat(String.valueOf(effective(key, null))).as("%s with no profile", key).isEqualTo("false");
            assertThat(String.valueOf(effective(key, "prod"))).as("%s in prod", key).isEqualTo("false");
            assertThat(String.valueOf(effective(key, "dev"))).as("%s in dev", key).isEqualTo("true");
        }
    }

    @Test
    @DisplayName("production has no default for its database or its keys, and exposes only health and info")
    void productionHasNoDefaults() throws IOException {
        assertThat(String.valueOf(read("application-prod.yaml", "spring.datasource.url"))).isEqualTo("${DB_URL}");
        assertThat(String.valueOf(read("application-prod.yaml", "spring.datasource.password"))).isEqualTo("${DB_PASSWORD}");
        assertThat(String.valueOf(read("application-prod.yaml", "spring.flyway.clean-disabled"))).isEqualTo("true");
        assertThat(String.valueOf(read("application-prod.yaml", "management.endpoints.web.exposure.include")))
                .isEqualTo("health,info");
        assertThat(String.valueOf(read("application-prod.yaml", "server.error.include-stacktrace"))).isEqualTo("never");
    }
}
