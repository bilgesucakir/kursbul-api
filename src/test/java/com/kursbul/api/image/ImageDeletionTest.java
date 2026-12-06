package com.kursbul.api.image;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;

import com.kursbul.api.service.image.ImageDeletionService;
import com.kursbul.api.support.InMemoryImageStorage;
import com.kursbul.api.support.SearchTestBase;
import com.kursbul.api.support.TestImages;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.mock.web.MockMultipartFile;

/**
 * The deletion queue (doc 25): a database trigger queues the files of every deleted picture row, whatever deleted it (a delete route,
 * or a cascade from a course, a venue or a provider); the job deletes the files; failures stay and are retried.
 */
class ImageDeletionTest extends SearchTestBase {

    @Autowired
    private InMemoryImageStorage storage;
    @Autowired
    private ImageDeletionService deletion;

    @BeforeEach
    void clean() {
        storage.reset();
        // Other test classes leave queue rows behind; this class counts its own.
        jdbc.update("delete from image_deletion");
    }

    private record Fx(Login owner, String providerId, String locationId, String courseId) {
        String base() {
            return "/api/v1/providers/" + providerId;
        }
    }

    private Fx fixture() throws Exception {
        Login owner = manager();
        String providerId = createProviderNamed(owner, "CLUB", "Queue " + newTag());
        int district = districtId(7, 0);
        String location = venueShown(owner, providerId, district, centreLat(district), centreLng(district), true, true, "Test Sokak 1", "Hall");
        String course = publish(owner, providerId, courseBody("SPORTS", "Queue course " + newTag()));
        return new Fx(owner, providerId, location, course);
    }

    private String upload(HttpMethod method, String url, Login who) throws Exception {
        var r = mvc.perform(multipart(method, url).file(new MockMultipartFile("file", "p.jpg", "image/jpeg", TestImages.jpeg(TestImages.quadrants(500, 300))))
                .header("Authorization", "Bearer " + who.token())).andReturn();
        assertThat(r.getResponse().getStatus()).as(r.getResponse().getContentAsString()).isIn(200, 201);
        return read(r.getResponse().getContentAsString(), "$.id");
    }

    private int count(String sql, Object... args) {
        return jdbc.queryForObject(sql, Integer.class, args);
    }

    private String baseKey(String imageId) {
        return jdbc.queryForObject("select base_key from image where id = ?::uuid", String.class, imageId);
    }

    private List<String> queued() {
        return jdbc.queryForList("select key_prefix from image_deletion order by id", String.class);
    }

    @Test
    void aDeleteRouteQueuesTheFilesAndTheJobDeletesThem() throws Exception {
        Fx f = fixture();
        String photo = upload(HttpMethod.POST, f.base() + "/courses/" + f.courseId() + "/photos", f.owner());
        String key = baseKey(photo);
        assertThat(storage.keys()).hasSize(3);
        assertThat(mvc.perform(authed(delete(f.base() + "/courses/" + f.courseId() + "/photos/" + photo), f.owner().token())).andReturn().getResponse().getStatus())
                .isEqualTo(204);
        assertThat(queued()).containsExactly(key + "/");
        assertThat(storage.keys()).as("files stay until the job runs").hasSize(3);

        ImageDeletionService.Result result = deletion.run();
        assertThat(result.deleted()).isEqualTo(1);
        assertThat(result.failed()).isZero();
        assertThat(result.pending()).isZero();
        assertThat(storage.keys()).isEmpty();
        assertThat(queued()).isEmpty();
        assertThat(deletion.run()).isEqualTo(new ImageDeletionService.Result(0, 0, 0));
    }

    @Test
    void aCascadeFromACourseAndAVenueQueuesTheFilesToo() throws Exception {
        Fx f = fixture();
        String coursePhoto = upload(HttpMethod.POST, f.base() + "/courses/" + f.courseId() + "/photos", f.owner());
        String venuePhoto = upload(HttpMethod.POST, f.base() + "/locations/" + f.locationId() + "/photos", f.owner());
        String a = baseKey(coursePhoto);
        String b = baseKey(venuePhoto);
        // The tables are changed directly: this is the database cascade, not a route.
        jdbc.update("delete from course where id = ?::uuid", f.courseId());
        assertThat(queued()).containsExactly(a + "/");
        assertThat(count("select count(*) from image where id = ?::uuid", coursePhoto)).isZero();
        jdbc.update("delete from location where id = ?::uuid", f.locationId());
        assertThat(queued()).containsExactly(a + "/", b + "/");
        assertThat(deletion.run().deleted()).isEqualTo(2);
        assertThat(storage.keys()).isEmpty();
    }

    @Test
    void aCascadeFromAProviderQueuesLogoCoverAndAllPhotos() throws Exception {
        Fx f = fixture();
        upload(HttpMethod.PUT, f.base() + "/logo", f.owner());
        upload(HttpMethod.PUT, f.base() + "/cover", f.owner());
        upload(HttpMethod.POST, f.base() + "/courses/" + f.courseId() + "/photos", f.owner());
        upload(HttpMethod.POST, f.base() + "/locations/" + f.locationId() + "/photos", f.owner());
        // Deleting a provider removes its rows through the cascades of the schema; images are among them.
        jdbc.update("delete from image where provider_id = ?::uuid and kind in ('PROVIDER_LOGO','PROVIDER_COVER')", f.providerId());
        assertThat(queued()).hasSize(2);
        jdbc.update("delete from course where provider_id = ?::uuid", f.providerId());
        jdbc.update("delete from location where provider_id = ?::uuid", f.providerId());
        assertThat(queued()).hasSize(4);
        jdbc.update("delete from provider_member where provider_id = ?::uuid", f.providerId());
        // The provider row itself: image rows reference it with ON DELETE CASCADE (checked here on a provider that has only a picture).
        Login owner = manager();
        String lone = createProviderNamed(owner, "CLUB", "Lone " + newTag());
        String logo = upload(HttpMethod.PUT, "/api/v1/providers/" + lone + "/logo", owner);
        String key = baseKey(logo);
        jdbc.update("delete from provider_member where provider_id = ?::uuid", lone);
        jdbc.update("delete from provider where id = ?::uuid", lone);
        assertThat(queued()).contains(key + "/");
        assertThat(count("select count(*) from image where provider_id = ?::uuid", lone)).isZero();
        assertThat(deletion.run().deleted()).isEqualTo(5);
        assertThat(storage.keys()).isEmpty();
    }

    @Test
    void aFailingStorageKeepsTheRowsAndCountsAttemptsAndALaterRunSucceeds() throws Exception {
        Fx f = fixture();
        String photo = upload(HttpMethod.POST, f.base() + "/courses/" + f.courseId() + "/photos", f.owner());
        mvc.perform(authed(delete(f.base() + "/courses/" + f.courseId() + "/photos/" + photo), f.owner().token()));
        storage.failDeletes = true;
        ImageDeletionService.Result first = deletion.run();
        assertThat(first.deleted()).isZero();
        assertThat(first.failed()).isEqualTo(1);
        assertThat(first.pending()).isEqualTo(1);
        deletion.run();
        assertThat(jdbc.queryForObject("select attempts from image_deletion", Integer.class)).isEqualTo(2);
        assertThat(jdbc.queryForObject("select last_attempt_at is not null from image_deletion", Boolean.class)).isTrue();
        assertThat(storage.keys()).hasSize(3);
        storage.failDeletes = false;
        assertThat(deletion.run().deleted()).isEqualTo(1);
        assertThat(storage.keys()).isEmpty();
        assertThat(queued()).isEmpty();
    }

    @Test
    void withoutAStorageTheRowsWaitAndAForeignPrefixIsNeverSentToTheStorage() throws Exception {
        jdbc.update("insert into image_deletion (key_prefix) values (?)", "img/" + UUID.randomUUID() + "/");
        jdbc.update("insert into image_deletion (key_prefix) values (?)", "../../etc/");
        jdbc.update("insert into image_deletion (key_prefix) values (?)", "");
        storage.available = false;
        ImageDeletionService.Result waiting = deletion.run();
        assertThat(waiting.deleted()).isZero();
        assertThat(waiting.pending()).isEqualTo(3);
        storage.available = true;
        storage.put("secret/keep.txt", new byte[] {1}, "text/plain");
        ImageDeletionService.Result done = deletion.run();
        assertThat(done.deleted()).isEqualTo(1);
        assertThat(done.pending()).isZero();
        assertThat(storage.has("secret/keep.txt")).isTrue();
    }

    @Test
    void theTriggerAlsoCoversDirectRowDeletesWithoutAnyApplicationCode() throws Exception {
        String id = createProviderNamed(manager(), "CLUB", "Trigger " + newTag());
        String imageId = UUID.randomUUID().toString();
        String key = "img/" + UUID.randomUUID();
        jdbc.update("insert into image (id, kind, provider_id, width, height, base_key, content_type) values (?::uuid, 'PROVIDER_LOGO', ?::uuid, 5, 5, ?, 'image/png')",
                imageId, id, key);
        assertThat(queued()).isEmpty();
        jdbc.update("delete from image where id = ?::uuid", imageId);
        assertThat(queued()).containsExactly(key + "/");
    }
}
