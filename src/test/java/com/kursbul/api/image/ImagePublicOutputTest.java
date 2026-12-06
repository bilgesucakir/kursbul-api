package com.kursbul.api.image;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;

import com.jayway.jsonpath.JsonPath;
import com.kursbul.api.support.InMemoryImageStorage;
import com.kursbul.api.support.SearchTestBase;
import com.kursbul.api.support.TestImages;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MvcResult;

/**
 * Where pictures show up (doc 25): the provider's logo and cover, the photos of a course, the thumbnail on the cards (search, map,
 * saved), and the venue photos, which the public only gets when the venue shows its exact address. Every address is built from the
 * public base address; the bucket endpoint never appears.
 */
class ImagePublicOutputTest extends SearchTestBase {

    @Autowired
    private InMemoryImageStorage storage;

    private String upload(HttpMethod method, String url, Login who, int expected) throws Exception {
        MvcResult r = mvc.perform(multipart(method, url).file(new MockMultipartFile("file", "p.jpg", "image/jpeg", TestImages.jpeg(TestImages.quadrants(900, 600))))
                .header("Authorization", "Bearer " + who.token())).andReturn();
        assertThat(r.getResponse().getStatus()).as(r.getResponse().getContentAsString()).isEqualTo(expected);
        return r.getResponse().getContentAsString();
    }

    @Test
    void logoCoverCoursePhotosAndThumbnailsReachThePublic() throws Exception {
        Login owner = manager();
        String tag = newTag();
        String providerId = createProviderNamed(owner, "CLUB", "Pics " + tag);
        int district = districtId(34, 0);
        String shown = venueShown(owner, providerId, district, 40.99, 29.03, true, true, "Test Sokak 1", "Hall");
        java.util.Map<String, Object> body = courseBody("SPORTS", "Pic course " + tag);
        body.put("locationMode", "VENUE");
        body.put("locationId", shown);
        String course = publish(owner, providerId, body);
        String base = "/api/v1/providers/" + providerId;

        String logo = upload(HttpMethod.PUT, base + "/logo", owner, 200);
        String cover = upload(HttpMethod.PUT, base + "/cover", owner, 200);
        String first = upload(HttpMethod.POST, base + "/courses/" + course + "/photos", owner, 201);
        String second = upload(HttpMethod.POST, base + "/courses/" + course + "/photos", owner, 201);
        String venuePhoto = upload(HttpMethod.POST, base + "/locations/" + shown + "/photos", owner, 201);

        // The public course page: ordered photos, and the photos of the venue it is held in (the venue shows its address).
        String page = publicOk("/api/v1/courses/" + course + "/public");
        assertThat(JsonPath.<List<String>>read(page, "$.photos[*].id")).containsExactly(read(first, "$.id"), read(second, "$.id"));
        assertThat(read(page, "$.photos[0].urls.small")).isEqualTo(read(first, "$.urls.small"));
        assertThat(JsonPath.<List<String>>read(page, "$.venuePhotos[*].id")).containsExactly(read(venuePhoto, "$.id"));

        // The public provider page: logo, cover, venues with photos.
        String provider = publicOk("/api/v1/providers/" + providerId + "/public");
        assertThat(read(provider, "$.logo.id")).isEqualTo(read(logo, "$.id"));
        assertThat(read(provider, "$.cover.id")).isEqualTo(read(cover, "$.id"));
        assertThat(JsonPath.<List<String>>read(provider, "$.venues[0].photos[*].id")).containsExactly(read(venuePhoto, "$.id"));

        // Cards: the first photo, small size, in search, on the map and in the saved list.
        String thumb = read(first, "$.urls.small");
        String search = publicOk("/api/v1/courses/search?q=" + tag);
        assertThat(read(search, "$.items[0].thumbnailUrl")).isEqualTo(thumb);
        String map = publicOk("/api/v1/courses/map?q=" + tag + "&districtId=" + districtId(34, 0));
        assertThat(read(map, "$.pins[0].courses[0].thumbnailUrl")).isEqualTo(thumb);
        Login family = plainUser();
        assertThat(mvc.perform(authed(putJson("/api/v1/accounts/" + family.accountId() + "/saved-courses/" + course, "{}"), family.token())).andReturn()
                .getResponse().getStatus()).isEqualTo(204);
        String saved = mvc.perform(authed(getReq("/api/v1/accounts/" + family.accountId() + "/saved-courses"), family.token())).andReturn().getResponse().getContentAsString();
        assertThat(read(saved, "$.items[0].card.thumbnailUrl")).isEqualTo(thumb);

        // Only public addresses, never the bucket.
        for (String json : List.of(page, provider, search, map, saved)) {
            assertThat(json).doesNotContain("r2.cloudflarestorage").doesNotContain("X-Amz").contains("\"https://images.test.example/img/");
        }
        // After the first photo is deleted, the second one is the thumbnail; with no photo the field is null.
        mvc.perform(authed(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete(base + "/courses/" + course + "/photos/" + read(first, "$.id")), owner.token()));
        assertThat(read(publicOk("/api/v1/courses/search?q=" + tag), "$.items[0].thumbnailUrl")).isEqualTo(read(second, "$.urls.small"));
        mvc.perform(authed(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete(base + "/courses/" + course + "/photos/" + read(second, "$.id")), owner.token()));
        String none = publicOk("/api/v1/courses/search?q=" + tag);
        assertThat((Object) JsonPath.read(none, "$.items[0].thumbnailUrl")).isNull();
        assertThat(JsonPath.<List<?>>read(publicOk("/api/v1/courses/" + course + "/public"), "$.photos")).isEmpty();
    }

    @Test
    void venuePhotosOfAVenueThatHidesItsAddressNeverReachThePublic() throws Exception {
        Login owner = manager();
        String tag = newTag();
        String providerId = createProviderNamed(owner, "CLUB", "Hidden pics " + tag);
        int district = districtId(34, 0);
        String hidden = venueShown(owner, providerId, district, 40.99, 29.03, false, true, "Gizli Sokak 7", "Hidden hall");
        java.util.Map<String, Object> body = courseBody("SPORTS", "Hidden course " + tag);
        body.put("locationMode", "VENUE");
        body.put("locationId", hidden);
        String course = publish(owner, providerId, body);
        String base = "/api/v1/providers/" + providerId;
        String photo = upload(HttpMethod.POST, base + "/locations/" + hidden + "/photos", owner, 201);
        String coursePhoto = upload(HttpMethod.POST, base + "/courses/" + course + "/photos", owner, 201);
        String venueKey = InMemoryImageStorage.keyOf(read(photo, "$.urls.small"));
        String venueFolder = venueKey.substring(0, venueKey.lastIndexOf('/'));

        // The owner sees the venue photo in his own answers.
        String own = mvc.perform(authed(getReq(base + "/locations/" + hidden), owner.token())).andReturn().getResponse().getContentAsString();
        assertThat(read(own, "$.photos[0].id")).isEqualTo(read(photo, "$.id"));

        // The public does not, anywhere.
        String page = publicOk("/api/v1/courses/" + course + "/public");
        assertThat(JsonPath.<List<?>>read(page, "$.venuePhotos")).isEmpty();
        assertThat(JsonPath.<List<?>>read(page, "$.photos")).hasSize(1); // the course photo itself is public
        String provider = publicOk("/api/v1/providers/" + providerId + "/public");
        assertThat(provider).doesNotContain(venueFolder).doesNotContain(read(photo, "$.id"));
        for (String json : List.of(page, provider, publicOk("/api/v1/courses/search?q=" + tag), publicOk("/api/v1/courses/map?q=" + tag + "&districtId=" + districtId(34, 0)),
                publicOk("/api/v1/providers/search?q=" + tag))) {
            assertThat(json).doesNotContain(venueFolder).doesNotContain(read(photo, "$.id"));
        }
        assertThat(page).contains(read(coursePhoto, "$.id"));

        // Switching the address on shows the photo; switching it off hides it again.
        jdbc.update("update location set show_exact_address = true where id = ?::uuid", hidden);
        assertThat(JsonPath.<List<String>>read(publicOk("/api/v1/courses/" + course + "/public"), "$.venuePhotos[*].id")).containsExactly(read(photo, "$.id"));
        jdbc.update("update location set show_exact_address = false where id = ?::uuid", hidden);
        assertThat(JsonPath.<List<?>>read(publicOk("/api/v1/courses/" + course + "/public"), "$.venuePhotos")).isEmpty();
    }

    @Test
    void draftAndInactiveCoursesShowNoPhotosToThePublic() throws Exception {
        Login owner = manager();
        String tag = newTag();
        String providerId = createProviderNamed(owner, "CLUB", "Draft pics " + tag);
        venueShown(owner, providerId, districtId(34, 0), 40.99, 29.03, true, true, "Test Sokak 1", "Hall");
        String draft = draft(owner, providerId, courseBody("SPORTS", "Draft course " + tag));
        upload(HttpMethod.POST, "/api/v1/providers/" + providerId + "/courses/" + draft + "/photos", owner, 201);
        assertThat(status("/api/v1/courses/" + draft + "/public")).isEqualTo(404);
        assertThat(itemNames(publicOk("/api/v1/courses/search?q=" + tag))).isEmpty();
    }

    @Test
    void theProviderAnswersOfTheOwnerShowLogoAndCoverAsImageObjects() throws Exception {
        Login owner = manager();
        String providerId = createProviderNamed(owner, "CLUB", "Own pics " + newTag());
        String before = mvc.perform(authed(getReq("/api/v1/providers/" + providerId), owner.token())).andReturn().getResponse().getContentAsString();
        assertThat((Object) JsonPath.read(before, "$.logo")).isNull();
        assertThat((Object) JsonPath.read(before, "$.cover")).isNull();
        assertThat(before).doesNotContain("logoImageId");
        String logo = upload(HttpMethod.PUT, "/api/v1/providers/" + providerId + "/logo", owner, 200);
        String after = mvc.perform(authed(getReq("/api/v1/providers/" + providerId), owner.token())).andReturn().getResponse().getContentAsString();
        Map<String, Object> shown = JsonPath.read(after, "$.logo");
        assertThat(shown).containsOnlyKeys("id", "width", "height", "urls");
        assertThat(read(after, "$.logo.urls.small")).isEqualTo(read(logo, "$.urls.small"));
    }
}
