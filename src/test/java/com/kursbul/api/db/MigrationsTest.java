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

    // The context starting at all means Flyway applied V1-V37 and Hibernate validate passed. Here we check Flyway itself.
    @Test
    void allMigrationsAreAppliedSuccessfully() {
        MigrationInfo[] applied = java.util.Arrays.stream(flyway.info().applied())
                .filter(m -> m.getVersion() != null) // skip the "schema creation" marker row
                .toArray(MigrationInfo[]::new);

        // V1-V41: every migration on main, the newest V35 (application steps in the chat thread), V36 (dues reminders), V37 (cover photo
        // removed), V38 (the free month is a flag on a STARTER or PRO membership), V39 (the weekly course match digest), V40 (payment dates)
        // and V41 (the last day of a term).
        assertThat(applied).hasSize(41);
        assertThat(applied).allSatisfy(m -> assertThat(m.getState()).isEqualTo(MigrationState.SUCCESS));
    }
}
