package com.kursbul.api.db;

import static org.assertj.core.api.Assertions.assertThat;

import com.kursbul.api.support.PostgisTestBase;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationInfo;
import org.flywaydb.core.api.MigrationState;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class MigrationsTest extends PostgisTestBase {

    @Autowired
    private Flyway flyway;

    // The context starting at all means Flyway applied V1-V25 and Hibernate validate passed. Here we check Flyway itself.
    @Test
    void everyMigrationIsAppliedSuccessfully() {
        MigrationInfo[] applied = java.util.Arrays.stream(flyway.info().applied())
                .filter(m -> m.getVersion() != null) // skip the "schema creation" marker row
                .toArray(MigrationInfo[]::new);

        // V26 and V27 belong to other branches; this one adds V28 (admin 2FA), so the exact count depends on the merge order.
        assertThat(applied).hasSizeGreaterThanOrEqualTo(25);
        assertThat(applied).allSatisfy(m -> assertThat(m.getState()).isEqualTo(MigrationState.SUCCESS));
    }
}
