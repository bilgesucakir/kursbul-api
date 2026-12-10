package com.kursbul.api.support;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * Base class for database tests: one PostGIS container shared by the whole test run.
 * Tests are skipped (not failed) when Docker is not available. Never connects to a real database.
 */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest
@ActiveProfiles("test")
// Tests never use the Apple key or client ids a developer may have in the local .env file.
@TestPropertySource(properties = {
        "kursbul.social.apple-team-id=", "kursbul.social.apple-key-id=",
        "kursbul.social.apple-private-key=", "kursbul.social.apple-private-key-path=",
        "kursbul.social.google-client-ids=", "kursbul.social.apple-client-ids="})
public abstract class PostgisTestBase {

    private static final PostgreSQLContainer POSTGIS = new PostgreSQLContainer(
            DockerImageName.parse("postgis/postgis:17-3.5").asCompatibleSubstituteFor("postgres"));

    // Started lazily, only when a Spring context is really built (so a missing Docker skips the tests first).
    // Testcontainers' cleanup removes it when the JVM exits, so all test classes share the one container.
    @DynamicPropertySource
    static void datasourceProperties(DynamicPropertyRegistry registry) {
        synchronized (POSTGIS) {
            if (!POSTGIS.isRunning()) {
                POSTGIS.start();
            }
        }
        registry.add("spring.datasource.url", POSTGIS::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGIS::getUsername);
        registry.add("spring.datasource.password", POSTGIS::getPassword);
        // Many test classes use their own property set, so many Spring contexts stay cached against the one container. Small pools that
        // give idle connections back keep the total under Postgres max_connections (100): no "too many clients" while a context starts.
        registry.add("spring.datasource.hikari.maximum-pool-size", () -> "3");
        registry.add("spring.datasource.hikari.minimum-idle", () -> "0");
        registry.add("spring.datasource.hikari.idle-timeout", () -> "10000");
    }
}
