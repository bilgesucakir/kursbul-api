package com.kursbul.api.db;

import static org.assertj.core.api.Assertions.assertThat;

import com.kursbul.api.support.PostgisTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

class ReferenceDataTest extends PostgisTestBase {

    @Autowired
    private JdbcTemplate jdbc;

    private long count(String sql) {
        Long n = jdbc.queryForObject(sql, Long.class);
        return n == null ? 0 : n;
    }

    // The test run shares one database: branches and sub-branches an admin added through the promote route (ADMIN_BRANCH_ADDED, not mapped)
    // are not seed data, so they are left out of the counts.
    private long adminAdded(String idKey, String extra) {
        return count("select count(distinct (details->>'" + idKey + "')::int) from activity_log "
                + "where action = 'ADMIN_BRANCH_ADDED' and details->>'mapped' = 'false' and details->>'" + idKey + "' is not null " + extra);
    }

    // The seed data has the expected number of rows in every reference table.
    @Test
    void seedRowCountsMatch() {
        assertThat(count("select count(*) from city")).isEqualTo(81);
        assertThat(count("select count(*) from district")).isEqualTo(973);
        assertThat(count("select count(*) from neighborhood")).isEqualTo(32_354);
        assertThat(count("select count(*) from branch_category")).isEqualTo(23);
        assertThat(count("select count(*) from branch") - adminAdded("branchId", "and details->>'subBranchId' is null")).isEqualTo(155);
        assertThat(count("select count(*) from sub_branch") - adminAdded("subBranchId", "")).isEqualTo(121);
        assertThat(count("select count(*) from branch_alias")).isEqualTo(95);
    }

    // V6 filled the centroid of every district (used for distance search).
    @Test
    void everyDistrictHasACentroid() {
        assertThat(count("select count(*) from district where centroid is null")).isZero();
    }

    // V5 removed the Beyzbol5 sub-branch.
    @Test
    void beyzbol5SubBranchIsGone() {
        assertThat(count("select count(*) from sub_branch where slug = 'beyzbol5'")).isZero();
    }

    // Aliases must be stored lowercase (the check constraint and the data agree).
    @Test
    void allAliasesAreLowercase() {
        assertThat(count("select count(*) from branch_alias where alias <> lower(alias)")).isZero();
    }

    // V7 gave every category a type, and all five course types have at least one category.
    @Test
    void everyCategoryHasATypeAndAllFiveTypesAreUsed() {
        assertThat(count("select count(*) from branch_category where type is null")).isZero();
        assertThat(count("select count(distinct type) from branch_category")).isEqualTo(5);
    }

    // The 9 categories that existed before V7 are all sports.
    @Test
    void originalNineCategoriesAreSports() {
        assertThat(count("select count(*) from branch_category where type = 'SPORTS'")).isEqualTo(9);
        assertThat(count("select count(*) from branch_category where slug in ('takim-sporlari', 'raket-sporlari', "
                + "'su-sporlari', 'dovus-sporlari', 'cimnastik-ve-dans', 'atletizm', 'kis-sporlari', "
                + "'fitness-ve-studyo', 'diger') and type = 'SPORTS'")).isEqualTo(9);
    }

    // V24 moved chess to the new Akıl ve Zeka Oyunları category (not sports), added squash, ayak tenisi and zeka oyunları,
    // and renamed Klinik Pilates to Sağlık için Pilates (same slug).
    @Test
    void v24BranchChanges() {
        assertThat(count("select count(*) from branch b join branch_category c on c.id = b.category_id "
                + "where b.slug in ('satranc', 'zeka-oyunlari') and c.slug = 'akil-ve-zeka-oyunlari' and c.type = 'CRAFTS_HOBBIES'")).isEqualTo(2);
        assertThat(count("select count(*) from branch where slug in ('squash', 'ayak-tenisi')")).isEqualTo(2);
        assertThat(count("select count(*) from sub_branch where slug = 'klinik-pilates' and name_tr = 'Sağlık için Pilates'")).isEqualTo(1);
        assertThat(count("select count(*) from branch_alias where alias in ('fıtık', 'parkour', 'futnet')")).isEqualTo(3);
    }
}
