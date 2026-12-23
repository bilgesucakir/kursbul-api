package com.kursbul.api.admin;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import com.kursbul.api.support.AdminTestBase;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;

/**
 * The admin lists of providers, courses, pictures and memberships, the course view and the counts on the account view (doc 23 section 8):
 * paging, filters, hidden things included, and no email, phone or health data anywhere.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class AdminCatalogTest extends AdminTestBase {

    private static final String A = "/api/v1/admin";

    private Login admin;
    private Org org;
    private String tag;
    private String published;
    private String draft;
    private String imageId;

    @BeforeEach
    void fixture() throws Exception {
        if (admin != null) {
            return;
        }
        admin = admin();
        tag = newTag();
        org = org();
        jdbc.update("update provider set name = ? where id = ?::uuid", "Işıklı Kulüp " + tag, org.providerId());
        published = course(org, "SPORTS", null);
        draft = course(org, "ART", null);
        // A draft: the unpublish route sets the hold too.
        ok("POST", admin, A + "/courses/" + draft + "/unpublish", "{\"note\":\"Catalog test\"}", 200);
        imageId = java.util.UUID.randomUUID().toString();
        jdbc.update("insert into image (id, kind, provider_id, width, height, base_key, content_type) values (?::uuid, 'PROVIDER_LOGO', ?::uuid, 10, 10, ?, 'image/jpeg')",
                imageId, org.providerId(), "img/" + java.util.UUID.randomUUID());
    }

    @Test
    void theProviderListFiltersAndShowsHiddenProvidersWithoutContactData() throws Exception {
        String json = ok("GET", admin, A + "/providers?q=isikli kulup " + tag.toLowerCase(), null, 200);
        assertThat(read(json, "$.totalElements")).isEqualTo("1");
        assertThat(read(json, "$.items[0].id")).isEqualTo(org.providerId());
        assertThat(read(json, "$.items[0].providerType")).isEqualTo("CLUB");
        assertThat(read(json, "$.items[0].courseCount")).isEqualTo("2");
        assertThat(read(json, "$.items[0].active")).isEqualTo("true");
        assertThat(read(json, "$.items[0].publiclyVisible")).isEqualTo("true");
        assertThat(read(json, "$.items[0].city")).isNotEqualTo("null");
        assertThat(json).doesNotContain(org.owner().email()).doesNotContain("\"email\"").doesNotContain("\"phone\"").doesNotContain("0532");

        // Inactive and hidden providers are in the list.
        ok("POST", admin, A + "/providers/" + org.providerId() + "/deactivate", "{}", 200);
        String hidden = ok("GET", admin, A + "/providers?q=" + tag + "&visible=false&active=false", null, 200);
        assertThat(read(hidden, "$.totalElements")).isEqualTo("1");
        assertThat(read(hidden, "$.items[0].publiclyVisible")).isEqualTo("false");
        assertThat(read(ok("GET", admin, A + "/providers?q=" + tag + "&visible=true", null, 200), "$.totalElements")).isEqualTo("0");
        ok("POST", admin, A + "/providers/" + org.providerId() + "/activate", "{}", 200);
        assertThat(read(ok("GET", admin, A + "/providers?q=" + tag + "&type=SCHOOL", null, 200), "$.totalElements")).isEqualTo("0");

        // Paging and bad input.
        String paged = ok("GET", admin, A + "/providers?size=1&page=0", null, 200);
        assertThat((List<?>) JsonPath.read(paged, "$.items")).hasSize(1);
        assertThat(errorCode("GET", admin, A + "/providers?size=101", null, 400)).isEqualTo("VALIDATION_FAILED");
        assertThat(errorCode("GET", admin, A + "/providers?type=NOPE", null, 400)).isEqualTo("INVALID_REQUEST");
    }

    @Test
    void theCourseListShowsEveryStatusAndTheHold() throws Exception {
        String all = ok("GET", admin, A + "/courses?providerId=" + org.providerId(), null, 200);
        assertThat(read(all, "$.totalElements")).isEqualTo("2");
        assertThat(read(ok("GET", admin, A + "/courses?providerId=" + org.providerId() + "&status=DRAFT", null, 200), "$.items[0].id")).isEqualTo(draft);
        String held = ok("GET", admin, A + "/courses?providerId=" + org.providerId() + "&onHold=true", null, 200);
        assertThat(read(held, "$.totalElements")).isEqualTo("1");
        assertThat(read(held, "$.items[0].onAdminHold")).isEqualTo("true");
        assertThat(read(held, "$.items[0].publiclyVisible")).isEqualTo("false");
        String pub = ok("GET", admin, A + "/courses?providerId=" + org.providerId() + "&onHold=false&type=SPORTS", null, 200);
        assertThat(read(pub, "$.items[0].id")).isEqualTo(published);
        assertThat(read(pub, "$.items[0].publiclyVisible")).isEqualTo("true");
        assertThat(read(pub, "$.items[0].providerName")).contains(tag);
        assertThat(read(ok("GET", admin, A + "/courses?providerId=" + org.providerId() + "&type=MUSIC", null, 200), "$.totalElements")).isEqualTo("0");
        assertThat(errorCode("GET", admin, A + "/courses?status=GONE", null, 400)).isEqualTo("INVALID_REQUEST");
        assertThat(read(ok("GET", admin, A + "/courses?size=1&page=1", null, 200), "$.page")).isEqualTo("1");
    }

    @Test
    void theCourseViewShowsEverythingTheProviderSeesPlusCountsAndNoPersonalData() throws Exception {
        Login applicant = plainUser();
        String app = applicationId(submit(applicant, sportsChildBody(published, "Mira", "Catalog", true, "Astım spreyi taşır")));
        String json = ok("GET", admin, A + "/courses/" + published, null, 200);
        assertThat(read(json, "$.course.id")).isEqualTo(published);
        assertThat(read(json, "$.providerId")).isEqualTo(org.providerId());
        assertThat(read(json, "$.publiclyVisible")).isEqualTo("true");
        assertThat(Integer.parseInt(read(json, "$.counts.applicationsTotal"))).isGreaterThanOrEqualTo(1);
        assertThat(Integer.parseInt(read(json, "$.counts.applications.SUBMITTED"))).isGreaterThanOrEqualTo(1);
        assertThat(read(json, "$.counts.applications.ACCEPTED")).isEqualTo("0");
        assertThat(json).doesNotContain("Astım").doesNotContain("Mira").doesNotContain(applicant.email()).doesNotContain(app);

        String held = ok("GET", admin, A + "/courses/" + draft, null, 200);
        assertThat(read(held, "$.course.onAdminHold")).isEqualTo("true");
        assertThat(read(held, "$.course.adminHoldNote")).isEqualTo("Catalog test");
        assertThat(read(held, "$.publiclyVisible")).isEqualTo("false");
        assertThat(errorCode("GET", admin, A + "/courses/" + random(), null, 404)).isEqualTo("COURSE_NOT_FOUND");
        assertThat(errorCode("GET", admin, A + "/courses/not-a-uuid", null, 400)).isEqualTo("INVALID_REQUEST");
    }

    @Test
    void theImageListShowsPictureAddressesAndVisibility() throws Exception {
        String json = ok("GET", admin, A + "/images?providerId=" + org.providerId(), null, 200);
        assertThat(read(json, "$.totalElements")).isEqualTo("1");
        assertThat(read(json, "$.items[0].id")).isEqualTo(imageId);
        assertThat(read(json, "$.items[0].kind")).isEqualTo("PROVIDER_LOGO");
        assertThat(read(json, "$.items[0].providerName")).contains(tag);
        assertThat(read(json, "$.items[0].image.urls.small")).isNotBlank();
        assertThat(read(json, "$.items[0].publiclyVisible")).isEqualTo("true");
        assertThat(read(ok("GET", admin, A + "/images?providerId=" + org.providerId() + "&kind=COURSE_PHOTO", null, 200), "$.totalElements")).isEqualTo("0");
        assertThat(errorCode("GET", admin, A + "/images?kind=SELFIE", null, 400)).isEqualTo("INVALID_REQUEST");
        // Newest first.
        List<String> dates = JsonPath.read(ok("GET", admin, A + "/images?size=100", null, 200), "$.items[*].createdAt");
        assertThat(dates).isSortedAccordingTo(java.util.Comparator.reverseOrder());
    }

    @Test
    void theMembershipListFollowsTheMembershipRules() throws Exception {
        // A new provider has no membership (the free month is the store's free trial of a plan, doc 27).
        String none0 = ok("GET", admin, A + "/memberships?state=NONE&size=100", null, 200);
        assertThat(JsonPath.<List<String>>read(none0, "$.items[*].providerId")).contains(org.providerId());
        assertThat(none0).doesNotContain("purchased").doesNotContain("payer");

        // STARTER in its free month: ACTIVE, plan STARTER, freeTrial true; the filters find it.
        jdbc.update("insert into provider_membership (id, provider_id, plan_id, source, status, store_original_transaction_id, store_product_id, starts_at, expires_at, free_trial) "
                + "values (gen_random_uuid(), ?::uuid, (select id from plan where code = 'STARTER'), 'APP_STORE', 'ACTIVE', ?, 'p', now() - interval '1 day', now() + interval '30 days', true)",
                org.providerId(), "tx-" + random());
        String trial = ok("GET", admin, A + "/memberships?plan=STARTER&freeTrial=true&size=100", null, 200);
        List<String> trialIds = JsonPath.read(trial, "$.items[*].providerId");
        assertThat(trialIds).contains(org.providerId());
        assertThat(JsonPath.<Boolean>read(trial, "$.items[" + trialIds.indexOf(org.providerId()) + "].freeTrial")).isTrue();
        assertThat(JsonPath.<List<String>>read(ok("GET", admin, A + "/memberships?freeTrial=false&size=100", null, 200), "$.items[*].providerId"))
                .doesNotContain(org.providerId());

        // The paid month: the same row without the flag.
        jdbc.update("update provider_membership set free_trial = false where provider_id = ?::uuid", org.providerId());
        String active = ok("GET", admin, A + "/memberships?state=ACTIVE&plan=STARTER&source=APP_STORE&size=100", null, 200);
        List<String> activeIds = JsonPath.read(active, "$.items[*].providerId");
        assertThat(activeIds).contains(org.providerId());
        int at = activeIds.indexOf(org.providerId());
        assertThat((String) JsonPath.read(active, "$.items[" + at + "].planCode")).isEqualTo("STARTER");
        assertThat((String) JsonPath.read(active, "$.items[" + at + "].source")).isEqualTo("APP_STORE");
        assertThat((Object) JsonPath.read(active, "$.items[" + at + "].expiresAt")).isNotNull();
        assertThat(JsonPath.<Boolean>read(active, "$.items[" + at + "].freeTrial")).isFalse();

        jdbc.update("update provider_membership set status = 'EXPIRED', expires_at = now() - interval '1 day' where provider_id = ?::uuid", org.providerId());
        List<String> none = JsonPath.read(ok("GET", admin, A + "/memberships?state=NONE&size=100", null, 200), "$.items[*].providerId");
        assertThat(none).contains(org.providerId());
        assertThat(errorCode("GET", admin, A + "/memberships?plan=GOLD", null, 400)).isEqualTo("VALIDATION_FAILED");
        assertThat(errorCode("GET", admin, A + "/memberships?plan=FREE_PERIOD", null, 400)).isEqualTo("VALIDATION_FAILED");
        assertThat(errorCode("GET", admin, A + "/memberships?state=SOON", null, 400)).isEqualTo("INVALID_REQUEST");
    }

    @Test
    void theAccountViewHasCountsWithoutContents() throws Exception {
        Login person = plainUser();
        submit(person, childBody(published, "Sayac", "Kisi"));
        String[] thread = startThread(person, org, "Counted but not shown");
        reportBy(person, "PROVIDER", org.providerId(), "Counted report");
        jdbc.update("insert into saved_course (account_id, course_id) values (?::uuid, ?::uuid)", person.accountId(), published);

        String json = ok("GET", admin, A + "/accounts/" + person.accountId(), null, 200);
        assertThat(read(json, "$.counts.applications")).isEqualTo("1");
        assertThat(read(json, "$.counts.savedCourses")).isEqualTo("1");
        assertThat(read(json, "$.counts.conversations")).isEqualTo("1");
        assertThat(read(json, "$.counts.reportsMade")).isEqualTo("1");
        assertThat(json).doesNotContain("Counted but not shown").doesNotContain("Counted report").doesNotContain(thread[0]);
    }
}
