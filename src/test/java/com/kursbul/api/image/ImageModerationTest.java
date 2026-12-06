package com.kursbul.api.image;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;

import com.jayway.jsonpath.JsonPath;
import com.kursbul.api.support.AdminTestBase;
import com.kursbul.api.support.InMemoryImageStorage;
import com.kursbul.api.support.TestImages;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.mock.web.MockMultipartFile;

/** Reporting a picture (target type IMAGE) and an admin removing one (doc 23, doc 25). */
class ImageModerationTest extends AdminTestBase {

    private static final String A = "/api/v1/admin";

    @Autowired
    private InMemoryImageStorage storage;

    private record Club(Org org, String courseId, String venueId, String tag) {
    }

    private Club club(boolean showExact) throws Exception {
        Login owner = manager();
        Login staff = manager();
        String tag = newTag();
        String providerId = createProviderNamed(owner, "CLUB", "Club " + tag);
        addMember(providerId, staff.accountId(), "STAFF");
        String venue = venueShown(owner, providerId, districtId(34, 0), 40.99, 29.03, showExact, true, "Test Sokak 1", "Main hall");
        Map<String, Object> body = courseBody("ART", "Kurs " + tag);
        body.put("locationMode", "VENUE");
        body.put("locationId", venue);
        String course = publish(owner, providerId, body);
        return new Club(orgOf(owner, staff, providerId), course, venue, tag);
    }

    private String upload(HttpMethod method, String url, Login who) throws Exception {
        var r = mvc.perform(multipart(method, url).file(new MockMultipartFile("file", "p.jpg", "image/jpeg", TestImages.jpeg(TestImages.quadrants(600, 400))))
                .header("Authorization", "Bearer " + who.token())).andReturn();
        assertThat(r.getResponse().getStatus()).as(r.getResponse().getContentAsString()).isIn(200, 201);
        return read(r.getResponse().getContentAsString(), "$.id");
    }

    private String coursePhoto(Club c) throws Exception {
        return upload(HttpMethod.POST, "/api/v1/providers/" + c.org().providerId() + "/courses/" + c.courseId() + "/photos", c.org().owner());
    }

    private String venuePhoto(Club c) throws Exception {
        return upload(HttpMethod.POST, "/api/v1/providers/" + c.org().providerId() + "/locations/" + c.venueId() + "/photos", c.org().owner());
    }

    // ---------------------------------------------------------------- admin removal

    @Test
    void anAdminRemovesAPictureWithANoteAndItIsLoggedAndItsFilesAreQueued() throws Exception {
        Login admin = admin();
        Club c = club(true);
        String photo = coursePhoto(c);
        String baseKey = jdbc.queryForObject("select base_key from image where id = ?::uuid", String.class, photo);

        String answer = ok("DELETE", admin, A + "/images/" + photo, "{\"note\":\"Shows a child's face\"}", 200);
        assertThat(read(answer, "$.id")).isEqualTo(photo);
        assertThat(read(answer, "$.kind")).isEqualTo("COURSE_PHOTO");
        assertThat(read(answer, "$.providerId")).isEqualTo(c.org().providerId());
        assertThat(count("select count(*) from image where id = ?::uuid", photo)).isZero();
        assertThat(count("select count(*) from image_deletion where key_prefix = ?", baseKey + "/")).isEqualTo(1);
        assertThat(JsonPath.<List<?>>read(publicOk("/api/v1/courses/" + c.courseId() + "/public"), "$.photos")).isEmpty();

        List<Map<String, Object>> log = logRows("ADMIN_IMAGE_REMOVED", photo);
        assertThat(log).hasSize(1);
        assertThat(log.get(0).get("actor")).isEqualTo(admin.accountId());
        assertThat(log.get(0).get("actor_role")).isEqualTo("ADMIN");
        assertThat(log.get(0).get("provider")).isEqualTo(c.org().providerId());
        assertThat(log.get(0).get("target_type")).isEqualTo("IMAGE");
        assertThat((String) log.get(0).get("details")).contains("Shows a child's face").contains("COURSE_PHOTO").doesNotContain("img/");

        // Gone: a second removal and an unknown id are 404.
        assertThat(errorCode("DELETE", admin, A + "/images/" + photo, null, 404)).isEqualTo("IMAGE_NOT_FOUND");
        assertThat(errorCode("DELETE", admin, A + "/images/" + UUID.randomUUID(), "{}", 404)).isEqualTo("IMAGE_NOT_FOUND");
    }

    @Test
    void theNoteIsOptionalAndLogoCoverAndVenuePhotosCanBeRemovedToo() throws Exception {
        Login admin = admin();
        Club c = club(true);
        String base = "/api/v1/providers/" + c.org().providerId();
        String logo = upload(HttpMethod.PUT, base + "/logo", c.org().owner());
        String cover = upload(HttpMethod.PUT, base + "/cover", c.org().owner());
        String venue = venuePhoto(c);
        assertThat(read(ok("DELETE", admin, A + "/images/" + logo, null, 200), "$.kind")).isEqualTo("PROVIDER_LOGO");
        assertThat(read(ok("DELETE", admin, A + "/images/" + cover, "{}", 200), "$.kind")).isEqualTo("PROVIDER_COVER");
        assertThat(read(ok("DELETE", admin, A + "/images/" + venue, "{\"note\":\"x\"}", 200), "$.kind")).isEqualTo("LOCATION_PHOTO");
        assertThat(count("select count(*) from image where provider_id = ?::uuid", c.org().providerId())).isZero();
        assertThat(count("select count(*) from image_deletion where key_prefix like 'img/%'") ).isGreaterThanOrEqualTo(3);
        // The provider's team sees the removal in its own activity history, without keys.
        String history = ok("GET", c.org().owner(), base + "/activity?size=50", null, 200);
        assertThat(history).contains("ADMIN_IMAGE_REMOVED").doesNotContain("img/");
    }

    @Test
    void aLongNoteIsRefused() throws Exception {
        Login admin = admin();
        Club c = club(true);
        String photo = coursePhoto(c);
        assertThat(errorCode("DELETE", admin, A + "/images/" + photo, "{\"note\":\"" + "x".repeat(2_000) + "\"}", 400)).isEqualTo("VALIDATION_FAILED");
        assertThat(count("select count(*) from image where id = ?::uuid", photo)).isEqualTo(1);
    }

    // ---------------------------------------------------------------- reports

    private String reports(Login u) {
        return uBase(u) + "/reports";
    }

    @Test
    void aPublicPictureCanBeReportedAndTheAdminSeesItInContext() throws Exception {
        Login admin = admin();
        Club c = club(true);
        String photo = coursePhoto(c);
        Login family = plainUser();
        String created = ok("POST", family, reports(family), report("IMAGE", photo, "Not about this course"), 201);
        assertThat(read(created, "$.targetType")).isEqualTo("IMAGE");
        String id = read(created, "$.id");
        assertThat(JsonPath.<List<String>>read(ok("GET", family, reports(family), null, 200), "$.items[*].targetType")).containsExactly("IMAGE");
        // The same person cannot report it twice while the first report is open.
        assertThat(errorCode("POST", family, reports(family), report("IMAGE", photo, "Again"), 409)).isEqualTo("ALREADY_REPORTED");

        String detail = ok("GET", admin, A + "/reports/" + id, null, 200);
        assertThat(read(detail, "$.targetType")).isEqualTo("IMAGE");
        assertThat(read(detail, "$.target.exists")).isEqualTo("true");
        assertThat(read(detail, "$.target.image.id")).isEqualTo(photo);
        assertThat(read(detail, "$.target.image.kind")).isEqualTo("COURSE_PHOTO");
        assertThat(read(detail, "$.target.image.providerId")).isEqualTo(c.org().providerId());
        assertThat(read(detail, "$.target.image.courseId")).isEqualTo(c.courseId());
        assertThat(read(detail, "$.target.image.publiclyVisible")).isEqualTo("true");
        assertThat(read(detail, "$.target.image.image.urls.small")).startsWith(InMemoryImageStorage.PUBLIC_BASE);

        // The admin removes the picture; the report still opens and says the target is gone.
        ok("DELETE", admin, A + "/images/" + photo, "{\"note\":\"Removed after report\"}", 200);
        String after = ok("GET", admin, A + "/reports/" + id, null, 200);
        assertThat(read(after, "$.target.exists")).isEqualTo("false");
        ok("POST", admin, A + "/reports/" + id + "/resolve", "{\"note\":\"picture removed\"}", 200);
    }

    @Test
    void aPictureTheCallerCannotSeeAnswersLikeAMissingOne() throws Exception {
        Club shown = club(true);
        Club hidden = club(false);
        Login family = plainUser();
        String missing = ok("POST", family, reports(family), report("IMAGE", random(), "x"), 404);
        assertThat(read(missing, "$.code")).isEqualTo("IMAGE_NOT_FOUND");

        // A photo of a draft course.
        String draft = draft(shown.org().owner(), shown.org().providerId(), courseBody("ART", "Draft " + shown.tag()));
        String draftPhoto = upload(HttpMethod.POST, "/api/v1/providers/" + shown.org().providerId() + "/courses/" + draft + "/photos", shown.org().owner());
        assertThat(ok("POST", family, reports(family), report("IMAGE", draftPhoto, "x"), 404)).isEqualTo(missing);

        // A photo of a venue that hides its address; the same photo once the address is shown.
        String hiddenVenuePhoto = venuePhoto(hidden);
        assertThat(ok("POST", family, reports(family), report("IMAGE", hiddenVenuePhoto, "x"), 404)).isEqualTo(missing);
        String shownVenuePhoto = venuePhoto(shown);
        ok("POST", family, reports(family), report("IMAGE", shownVenuePhoto, "visible venue"), 201);

        // The logo of a provider an admin switched off.
        String logo = upload(HttpMethod.PUT, "/api/v1/providers/" + hidden.org().providerId() + "/logo", hidden.org().owner());
        ok("POST", family, reports(family), report("IMAGE", logo, "logo is fine while active"), 201);
        Login admin = admin();
        ok("POST", admin, A + "/providers/" + hidden.org().providerId() + "/deactivate", "{}", 200);
        Login other = plainUser();
        assertThat(ok("POST", other, reports(other), report("IMAGE", logo, "x"), 404)).isEqualTo(missing);
    }
}
