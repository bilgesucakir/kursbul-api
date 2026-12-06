package com.kursbul.api.admin;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import com.kursbul.api.support.AdminTestBase;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;

/**
 * The admin panel's lists and counts (doc 23 section 7): overview, account list without contact data and logged per page (A1),
 * applications without health data (A6) and logged, branch counts and the "Diğer" names.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class AdminDirectoryTest extends AdminTestBase {

    private static final String A = "/api/v1/admin";

    private Login admin;
    private Org org;
    private String tag;
    private String sportsCourse;
    private String healthApplication;
    private Login applicant;

    @BeforeEach
    void fixture() throws Exception {
        if (admin != null) {
            return;
        }
        admin = admin();
        tag = newTag();
        org = org();
        sportsCourse = course(org, "SPORTS", null);
        applicant = plainUser();
        rename(applicant, "Zerrin" + tag, "Işıkçı");
        healthApplication = applicationId(submit(applicant, sportsChildBody(sportsCourse, "Kaan", "Directory", true, "Astım spreyi taşır")));
    }

    @Test
    void theOverviewCountsEverythingWithoutNames() throws Exception {
        String json = ok("GET", admin, A + "/overview", null, 200);
        assertThat(((Number) JsonPath.read(json, "$.accountsByType.ADMIN")).longValue()).isGreaterThanOrEqualTo(1);
        assertThat(((Number) JsonPath.read(json, "$.accountsByType.USER")).longValue()).isGreaterThanOrEqualTo(1);
        assertThat(((Number) JsonPath.read(json, "$.accountsByStatus.DISABLED")).longValue()).isGreaterThanOrEqualTo(0);
        assertThat(((Number) JsonPath.read(json, "$.providers.active")).longValue()).isGreaterThanOrEqualTo(1);
        assertThat(((Number) JsonPath.read(json, "$.coursesByStatus.PUBLISHED")).longValue()).isGreaterThanOrEqualTo(1);
        assertThat(((Number) JsonPath.read(json, "$.applicationsLast30Days")).longValue()).isGreaterThanOrEqualTo(1);
        assertThat(json).doesNotContain(applicant.email(), "Zerrin");

        // A provider whose only managers are suspended is counted as hidden.
        long before = ((Number) JsonPath.read(json, "$.providers.noActiveManager")).longValue();
        Org lonely = org();
        jdbc.update("update account set status = 'DISABLED' where id in (?::uuid, ?::uuid)", lonely.owner().accountId(), lonely.staff().accountId());
        long after = ((Number) JsonPath.read(ok("GET", admin, A + "/overview", null, 200), "$.providers.noActiveManager")).longValue();
        assertThat(after).isEqualTo(before + 1);
    }

    @Test
    void theAccountListSearchesByNameShowsNoContactDataAndEveryPageIsLogged() throws Exception {
        String json = ok("GET", admin, A + "/accounts?q=zerrin" + tag.toLowerCase(), null, 200);
        assertThat(read(json, "$.totalElements")).isEqualTo("1");
        assertThat(read(json, "$.items[0].id")).isEqualTo(applicant.accountId());
        assertThat(read(json, "$.items[0].accountType")).isEqualTo("USER");
        assertThat(json).doesNotContain(applicant.email()).doesNotContain("\"email\"").doesNotContain("phone").doesNotContain("birthDate");

        // Turkish letters fold like the public search: dotless / dotted i in both cases, and ş, ğ, ü, ö, ç typed without a Turkish keyboard.
        for (String q : List.of(tag + " isikci", tag + " ISIKCI", tag + " Işıkçı", tag.toUpperCase(java.util.Locale.ROOT) + " IŞIKÇI", tag + " işikçi")) {
            String found = ok("GET", admin, A + "/accounts?q=" + q, null, 200); // MockMvc encodes the URL itself
            assertThat(read(found, "$.totalElements")).as(q).isEqualTo("1");
        }
        // Wildcards are plain characters: unescaped, "%_" + tag would match "Zerrin" + tag (the "_" taking the "n").
        assertThat(read(ok("GET", admin, A + "/accounts?q=%_" + tag, null, 200), "$.totalElements")).isEqualTo("0");
        // Filters.
        assertThat(read(ok("GET", admin, A + "/accounts?type=PROVIDER_MANAGER&q=zerrin" + tag, null, 200), "$.totalElements")).isEqualTo("0");
        List<String> admins = JsonPath.read(ok("GET", admin, A + "/accounts?type=ADMIN&size=100", null, 200), "$.items[*].accountType");
        assertThat(admins).isNotEmpty().allMatch("ADMIN"::equals);
        assertThat(errorCode("GET", admin, A + "/accounts?type=ROOT", null, 400)).isEqualTo("INVALID_REQUEST");
        assertThat(errorCode("GET", admin, A + "/accounts?size=101", null, 400)).isEqualTo("VALIDATION_FAILED");
        // Contact data in the URL is refused, not ignored, and nothing is listed or logged for it.
        assertThat(errorCode("GET", admin, A + "/accounts?email=" + applicant.email(), null, 400)).isEqualTo("INVALID_REQUEST");
        assertThat(errorCode("GET", admin, A + "/accounts?phone=05321234567", null, 400)).isEqualTo("INVALID_REQUEST");

        List<Map<String, Object>> rows = jdbc.queryForList(
                "select actor_account_id::text actor, details::text details from activity_log where action = 'ADMIN_ACCOUNTS_LISTED' and actor_account_id = ?::uuid",
                admin.accountId());
        assertThat(rows).hasSizeGreaterThanOrEqualTo(4);
        // The name search is free text about a person: only "there was one" is kept.
        assertThat(rows).allSatisfy(r -> assertThat((String) r.get("details")).doesNotContain("Zerrin").doesNotContain(tag));
        assertThat(rows).anySatisfy(r -> assertThat((String) r.get("details")).contains("\"nameSearch\": true"));
    }

    @Test
    void applicationsAreListedAndShownWithoutHealthDataAndTheViewIsLogged() throws Exception {
        String list = ok("GET", admin, A + "/applications?providerId=" + org.providerId(), null, 200);
        assertThat(read(list, "$.totalElements")).isEqualTo("1");
        assertThat(read(list, "$.items[0].id")).isEqualTo(healthApplication);
        assertThat(read(list, "$.items[0].providerId")).isEqualTo(org.providerId());
        assertThat(read(list, "$.items[0].applicantFirstName")).isEqualTo("Kaan");
        assertThat(list).doesNotContain("Astım").doesNotContain("heightCm").doesNotContain("0532");
        assertThat(read(ok("GET", admin, A + "/applications?providerId=" + org.providerId() + "&status=ACCEPTED", null, 200), "$.totalElements"))
                .isEqualTo("0");
        assertThat(read(ok("GET", admin, A + "/applications?courseId=" + sportsCourse + "&type=SPORTS&from=2020-01-01", null, 200), "$.totalElements"))
                .isEqualTo("1");
        assertThat(errorCode("GET", admin, A + "/applications?from=2026-02-01&to=2026-01-01", null, 400)).isEqualTo("INVALID_PERIOD");

        String detail = ok("GET", admin, A + "/applications/" + healthApplication, null, 200);
        assertThat(read(detail, "$.applicant.firstName")).isEqualTo("Kaan");
        assertThat(read(detail, "$.guardian.firstName")).isEqualTo("Guardian");
        assertThat(read(detail, "$.accountId")).isEqualTo(applicant.accountId());
        // A6: no health data at all, not even an empty block.
        assertThat(detail).doesNotContain("health\"").doesNotContain("heightCm").doesNotContain("weightKg").doesNotContain("Astım")
                .doesNotContain("supportNeeds");
        // The provider's own view does show it, so the data is really there.
        String provider = ok("GET", org.owner(), "/api/v1/providers/" + org.providerId() + "/applications/" + healthApplication, null, 200);
        assertThat(provider).contains("Astım");

        List<Map<String, Object>> rows = logRows("ADMIN_APPLICATION_VIEWED", healthApplication);
        assertThat(rows).hasSize(1);
        assertThat(rows.get(0)).containsEntry("subject", applicant.accountId()).containsEntry("actor_role", "ADMIN");
        assertThat(rows.get(0).get("provider")).isNull();
        assertThat(count("select count(*) from activity_log where action = 'ADMIN_APPLICATIONS_LISTED' and actor_account_id = ?::uuid", admin.accountId()))
                .isGreaterThanOrEqualTo(3);
        assertThat(errorCode("GET", admin, A + "/applications/" + random(), null, 404)).isEqualTo("APPLICATION_NOT_FOUND");
    }

    @Test
    void branchesAreCountedPerTypeCategoryBranchAndSubBranchIncludingInactiveOnes() throws Exception {
        int branch = branchOf("ART");
        String before = ok("GET", admin, A + "/branches", null, 200);
        List<Object> types = JsonPath.read(before, "$.types[*].type");
        assertThat(types).containsExactly("SPORTS", "ART", "MUSIC", "CRAFTS_HOBBIES", "EDUCATION");
        long count = branchCount(before, branch);
        String draft = draft(org.owner(), org.providerId(), courseBody("ART", "Branş sayımı " + tag));
        assertThat(draft).isNotBlank();
        String after = ok("GET", admin, A + "/branches", null, 200);
        assertThat(branchCount(after, branch)).isEqualTo(count + 1);
        int inactive = jdbc.queryForObject("select count(*) from branch where not active", Integer.class);
        List<Object> listed = JsonPath.read(after, "$.types[*].categories[*].branches[?(@.active == false)].id");
        assertThat(listed).hasSize(inactive - ((List<?>) JsonPath.read(after, "$.uncategorized[?(@.active == false)]")).size());
    }

    private static long branchCount(String json, int branchId) {
        List<Number> n = JsonPath.read(json, "$.types[*].categories[*].branches[?(@.id == " + branchId + ")].courseCount");
        return n.get(0).longValue();
    }

    @Test
    void customBranchNamesAreGroupedIgnoringCaseSpacesAndTurkishLetters() throws Exception {
        // The Turkish i pairs (ı / I, i / İ) and ş, ğ, ü, ö, ç fold like the public search (fold_tr, V11), whatever the database locale.
        for (String spelling : List.of("Zıpzıp Şişe" + tag, " ZIPZIP ŞİŞE" + tag.toUpperCase(java.util.Locale.ROOT) + " ", "zipzip sise" + tag)) {
            Map<String, Object> body = courseBody("CRAFTS_HOBBIES", "Diğer " + tag);
            body.remove("branchId");
            body.put("customBranchName", spelling);
            draft(org.owner(), org.providerId(), body);
        }
        String json = ok("GET", admin, A + "/custom-branches?type=CRAFTS_HOBBIES&size=100", null, 200);
        List<Number> counts = JsonPath.read(json, "$.items[?(@.name =~ /(?i).*" + tag + "/)].courseCount");
        assertThat(counts).hasSize(1);
        assertThat(counts.get(0).longValue()).isEqualTo(3);
        assertThat(read(ok("GET", admin, A + "/custom-branches?type=MUSIC&size=100", null, 200), "$.items")).doesNotContain(tag);
    }
}
