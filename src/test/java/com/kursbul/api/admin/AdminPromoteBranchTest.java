package com.kursbul.api.admin;

import static org.assertj.core.api.Assertions.assertThat;

import com.kursbul.api.support.AdminTestBase;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;

/**
 * "Add a Diğer name to the fixed list" (doc 23 section 11): a branch or sub-branch is created (or an existing branch is the target) and
 * only the courses of that type with the matching custom name move; the checks, the log entry and the public reference list.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class AdminPromoteBranchTest extends AdminTestBase {

    private static final String A = "/api/v1/admin";

    private Login admin;
    private Org org;

    @BeforeEach
    void fixture() throws Exception {
        if (admin == null) {
            admin = admin();
            org = org();
        }
    }

    private String customCourse(String type, String customName) throws Exception {
        Map<String, Object> body = courseBody(type, "Diğer kurs " + newTag());
        body.remove("branchId");
        body.put("customBranchName", customName);
        return draft(org.owner(), org.providerId(), body);
    }

    private int categoryOf(String type) {
        return jdbc.queryForObject("select id from branch_category where type = ? and active order by id limit 1", Integer.class, type);
    }

    private static Map<String, Object> promote(String type, String name, Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("type", type);
        m.put("name", name);
        for (int i = 0; i + 1 < kv.length; i += 2) {
            m.put((String) kv[i], kv[i + 1]);
        }
        return m;
    }

    @Test
    void aBranchIsCreatedAndOnlyTheMatchingCoursesOfThatTypeMove() throws Exception {
        String tag = newTag();
        String custom = "Pota Sanatı " + tag;
        String a = customCourse("CRAFTS_HOBBIES", custom);
        String b = customCourse("CRAFTS_HOBBIES", "  POTA SANATI " + tag.toUpperCase(java.util.Locale.ROOT) + " ");
        String other = customCourse("CRAFTS_HOBBIES", "Başka ad " + tag);
        String otherType = customCourse("MUSIC", custom);

        String json = ok("POST", admin, A + "/custom-branches/promote", toJson(promote("CRAFTS_HOBBIES", custom, "categoryId", categoryOf("CRAFTS_HOBBIES"),
                "nameTr", "Pota Sanatı " + tag, "nameEn", "Pottery " + tag, "note", "Sık yazılan ad")), 200);
        assertThat(read(json, "$.movedCourses").toString()).isEqualTo("2");
        assertThat(read(json, "$.subBranchId")).isEqualTo("null");
        int branchId = Integer.parseInt(read(json, "$.branchId").toString());

        assertThat(jdbc.queryForObject("select branch_id from course where id = ?::uuid", Integer.class, a)).isEqualTo(branchId);
        assertThat(jdbc.queryForObject("select branch_id from course where id = ?::uuid", Integer.class, b)).isEqualTo(branchId);
        assertThat(jdbc.queryForObject("select custom_branch_name from course where id = ?::uuid", String.class, a)).isNull();
        // Another name and another type stay as they were.
        assertThat(jdbc.queryForObject("select custom_branch_name from course where id = ?::uuid", String.class, other)).startsWith("Başka ad");
        assertThat(jdbc.queryForObject("select custom_branch_name from course where id = ?::uuid", String.class, otherType)).isEqualTo(custom);
        assertThat(jdbc.queryForObject("select branch_id from course where id = ?::uuid", Integer.class, otherType)).isNull();
        // The slug came from the Turkish name, the log has ids and the note, never the custom name.
        assertThat(jdbc.queryForObject("select slug from branch where id = ?", String.class, branchId)).isEqualTo("pota-sanati-" + tag.toLowerCase(java.util.Locale.ROOT));
        List<Map<String, Object>> rows = jdbc.queryForList("select actor_role, target_type, details::text details from activity_log "
                + "where action = 'ADMIN_BRANCH_ADDED' and details::text like ?", "%\"branchId\": " + branchId + "%");
        assertThat(rows).hasSize(1);
        assertThat(rows.get(0)).containsEntry("actor_role", "ADMIN").containsEntry("target_type", "BRANCH");
        assertThat((String) rows.get(0).get("details")).contains("\"movedCourses\": 2", "Sık yazılan ad").doesNotContain(custom);
        // The public reference list shows the new branch at once (cache evicted).
        String list = ok("GET", admin, "/api/v1/reference/branches?type=CRAFTS_HOBBIES", null, 200);
        assertThat(list).contains("Pota Sanatı " + tag);
        // The name is gone from the Diğer list.
        assertThat(ok("GET", admin, A + "/custom-branches?type=CRAFTS_HOBBIES&size=100", null, 200)).doesNotContain("Pota Sanatı " + tag);
    }

    @Test
    void aSubBranchIsCreatedUnderTheParentAndTheCoursesGetTheLink() throws Exception {
        String tag = newTag();
        String custom = "Mini Alt Dal " + tag;
        String course = customCourse("MUSIC", custom);
        int parent = jdbc.queryForObject("select b.id from branch b join branch_category c on c.id = b.category_id where c.type = 'MUSIC' and b.active order by b.id limit 1", Integer.class);

        String json = ok("POST", admin, A + "/custom-branches/promote", toJson(promote("MUSIC", custom, "parentBranchId", parent,
                "nameTr", "Mini Alt Dal " + tag, "nameEn", "Mini " + tag)), 200);
        int subId = Integer.parseInt(read(json, "$.subBranchId").toString());
        assertThat(read(json, "$.branchId").toString()).isEqualTo(String.valueOf(parent));
        assertThat(read(json, "$.movedCourses").toString()).isEqualTo("1");
        assertThat(jdbc.queryForObject("select branch_id from course where id = ?::uuid", Integer.class, course)).isEqualTo(parent);
        assertThat(count("select count(*) from course_sub_branch where course_id = ?::uuid and sub_branch_id = ?", course, subId)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select custom_branch_name from course where id = ?::uuid", String.class, course)).isNull();
        assertThat(count("select count(*) from activity_log where action = 'ADMIN_BRANCH_ADDED' and target_type = 'SUB_BRANCH' and details::text like ?",
                "%\"subBranchId\": " + subId + "%")).isEqualTo(1);
    }

    @Test
    void aTargetBranchTakesTheCoursesWithoutCreatingAnything() throws Exception {
        String tag = newTag();
        String custom = "Eski ad " + tag;
        String course = customCourse("ART", custom);
        int target = jdbc.queryForObject("select b.id from branch b join branch_category c on c.id = b.category_id where c.type = 'ART' and b.active order by b.id limit 1", Integer.class);
        int before = count("select count(*) from branch");
        String json = ok("POST", admin, A + "/custom-branches/promote", toJson(promote("ART", custom, "targetBranchId", target)), 200);
        assertThat(read(json, "$.movedCourses").toString()).isEqualTo("1");
        assertThat(jdbc.queryForObject("select branch_id from course where id = ?::uuid", Integer.class, course)).isEqualTo(target);
        assertThat(count("select count(*) from branch")).isEqualTo(before);
        // A branch of another type is refused.
        String music = customCourse("ART", "Eski ad iki " + tag);
        int musicBranch = jdbc.queryForObject("select b.id from branch b join branch_category c on c.id = b.category_id where c.type = 'MUSIC' and b.active order by b.id limit 1", Integer.class);
        assertThat(errorCode("POST", admin, A + "/custom-branches/promote", toJson(promote("ART", "Eski ad iki " + tag, "targetBranchId", musicBranch)), 400))
                .isEqualTo("BRANCH_TYPE_MISMATCH");
        assertThat(jdbc.queryForObject("select branch_id from course where id = ?::uuid", Integer.class, music)).isNull();
    }

    @Test
    void aCategoryOfAnotherTypeIs400AndNothingMoves() throws Exception {
        String tag = newTag();
        String custom = "Yanlış kategori " + tag;
        String course = customCourse("CRAFTS_HOBBIES", custom);
        assertThat(errorCode("POST", admin, A + "/custom-branches/promote", toJson(promote("CRAFTS_HOBBIES", custom, "categoryId", categoryOf("MUSIC"),
                "nameTr", "Yanlış " + tag, "nameEn", "Wrong " + tag)), 400)).isEqualTo("CATEGORY_TYPE_MISMATCH");
        assertThat(jdbc.queryForObject("select custom_branch_name from course where id = ?::uuid", String.class, course)).isEqualTo(custom);
        assertThat(count("select count(*) from branch where name_en = ?", "Wrong " + tag)).isZero();
    }

    @Test
    void aNameThatIsNotInTheDigerListIs404() throws Exception {
        assertThat(errorCode("POST", admin, A + "/custom-branches/promote", toJson(promote("ART", "Yok böyle ad " + newTag(), "categoryId", categoryOf("ART"),
                "nameTr", "Yok", "nameEn", "None")), 404)).isEqualTo("CUSTOM_BRANCH_NOT_FOUND");
    }

    @Test
    void aTakenSlugOrAnExistingNameIs409() throws Exception {
        String tag = newTag();
        String custom = "Çift Ad " + tag;
        customCourse("CRAFTS_HOBBIES", custom);
        int category = categoryOf("CRAFTS_HOBBIES");
        // The same folded name as an active branch of the type: BRANCH_EXISTS with the id of the existing one.
        Map<String, Object> existing = jdbc.queryForMap("select b.id, b.name_tr from branch b join branch_category c on c.id = b.category_id "
                + "where c.type = 'CRAFTS_HOBBIES' and b.active order by b.id limit 1");
        String json = ok("POST", admin, A + "/custom-branches/promote", toJson(promote("CRAFTS_HOBBIES", custom, "categoryId", category,
                "nameTr", ((String) existing.get("name_tr")).toUpperCase(java.util.Locale.forLanguageTag("tr")), "nameEn", "Dup " + tag)), 409);
        assertThat(read(json, "$.code")).isEqualTo("BRANCH_EXISTS");
        assertThat(json).contains(String.valueOf(existing.get("id")));
        // A slug that is already used.
        String slug = jdbc.queryForObject("select slug from branch order by id limit 1", String.class);
        assertThat(errorCode("POST", admin, A + "/custom-branches/promote", toJson(promote("CRAFTS_HOBBIES", custom, "categoryId", category,
                "nameTr", "Yeni " + tag, "nameEn", "New " + tag, "slug", slug)), 409)).isEqualTo("BRANCH_SLUG_EXISTS");
        assertThat(count("select count(*) from course where custom_branch_name = ?", custom)).isEqualTo(1);
    }

    @Test
    void onlyAnAdminMayPromote() throws Exception {
        String tag = newTag();
        String custom = "Yetkisiz " + tag;
        String course = customCourse("ART", custom);
        String body = toJson(promote("ART", custom, "categoryId", categoryOf("ART"), "nameTr", "Yetkisiz " + tag, "nameEn", "Nope " + tag));
        for (Login who : List.of(plainUser(), org.owner(), org.staff())) {
            assertThat(errorCode("POST", who, A + "/custom-branches/promote", body, 403)).isEqualTo("FORBIDDEN");
        }
        assertThat(jdbc.queryForObject("select custom_branch_name from course where id = ?::uuid", String.class, course)).isEqualTo(custom);
    }
}
