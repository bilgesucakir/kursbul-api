package com.kursbul.api.image;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;

import com.jayway.jsonpath.JsonPath;
import com.kursbul.api.support.InMemoryImageStorage;
import com.kursbul.api.support.SearchTestBase;
import com.kursbul.api.support.TestImages;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * The picture routes (docs/25-api-images.md): logo, cover, course photos, venue photos. Pictures go to an in-memory storage:
 * no network, no R2, no disk. The processing itself is tested in {@link ImageProcessorTest}.
 */
class ImageApiTest extends SearchTestBase {

    private static final Pattern KEY = Pattern.compile("^img/[0-9a-f-]{36}/(320|800|1600|128|256|512)\\.(jpg|png)$");

    @Autowired
    private InMemoryImageStorage storage;

    @BeforeEach
    void resetStorage() {
        storage.reset();
    }

    // ---------------------------------------------------------------- helpers

    private static MockHttpServletRequestBuilder deleteReq(String url) {
        return org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete(url);
    }

    /** An owner, a STAFF member, a provider with a primary venue and a published online course. */
    private record Fx(Login owner, Login staff, String providerId, String locationId, String courseId) {
        String base() {
            return "/api/v1/providers/" + providerId;
        }
    }

    private Fx fixture() throws Exception {
        Login owner = manager();
        Login staff = manager();
        String providerId = createProviderNamed(owner, "CLUB", "Images " + newTag());
        addMember(providerId, staff.accountId(), "STAFF");
        int district = districtId(7, 0);
        String location = venueShown(owner, providerId, district, centreLat(district), centreLng(district), true, true, "Test Sokak 1", "Hall");
        String course = publish(owner, providerId, courseBody("SPORTS", "Photo course " + newTag()));
        return new Fx(owner, staff, providerId, location, course);
    }

    private static byte[] photo() {
        return TestImages.jpeg(TestImages.quadrants(1_200, 800));
    }

    private MvcResult upload(HttpMethod method, String url, Login who, byte[] data) throws Exception {
        return upload(method, url, who, "file", "picture.jpg", data);
    }

    private MvcResult upload(HttpMethod method, String url, Login who, String part, String fileName, byte[] data) throws Exception {
        return mvc.perform(multipart(method, url).file(new MockMultipartFile(part, fileName, "application/octet-stream", data)).header("Authorization", "Bearer " + who.token())).andReturn();
    }

    private String ok(MvcResult r, int status) throws Exception {
        assertThat(r.getResponse().getStatus()).as(r.getResponse().getContentAsString()).isEqualTo(status);
        return r.getResponse().getContentAsString();
    }

    private String addCoursePhoto(Fx f, Login who) throws Exception {
        String body = ok(upload(HttpMethod.POST, f.base() + "/courses/" + f.courseId() + "/photos", who, photo()), 201);
        return read(body, "$.id");
    }

    private List<String> courseIdsInOrder(Fx f) throws Exception {
        String body = mvc.perform(authed(getReq(f.base() + "/courses/" + f.courseId()), f.owner().token())).andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.photos[*].id");
    }

    private int count(String sql, Object... args) {
        return jdbc.queryForObject(sql, Integer.class, args);
    }

    private int logRows(String providerId, String action) {
        return count("select count(*) from activity_log where provider_id = ?::uuid and action = ?", providerId, action);
    }

    // ---------------------------------------------------------------- upload result

    @Test
    void aCoursePhotoIsStoredInThreeSizesUnderRandomKeysWithCacheHeadersAndAType() throws Exception {
        Fx f = fixture();
        String body = ok(upload(HttpMethod.POST, f.base() + "/courses/" + f.courseId() + "/photos", f.owner(), photo()), 201);
        assertThat(JsonPath.<Integer>read(body, "$.width")).isEqualTo(1_200);
        assertThat(JsonPath.<Integer>read(body, "$.height")).isEqualTo(800);
        String small = read(body, "$.urls.small");
        String medium = read(body, "$.urls.medium");
        String large = read(body, "$.urls.large");
        for (String url : List.of(small, medium, large)) {
            assertThat(url).startsWith(InMemoryImageStorage.PUBLIC_BASE + "/img/");
            assertThat(InMemoryImageStorage.keyOf(url)).matches(KEY);
            assertThat(storage.has(InMemoryImageStorage.keyOf(url))).isTrue();
            assertThat(storage.contentType(InMemoryImageStorage.keyOf(url))).isEqualTo("image/jpeg");
        }
        assertThat(small).endsWith("/320.jpg");
        assertThat(medium).endsWith("/800.jpg");
        assertThat(large).endsWith("/1600.jpg");
        // 1200 wide: the large file is not enlarged to 1600.
        assertThat(TestImages.read(storage.file(InMemoryImageStorage.keyOf(large))).getWidth()).isEqualTo(1_200);
        assertThat(TestImages.read(storage.file(InMemoryImageStorage.keyOf(small))).getWidth()).isEqualTo(320);
        // One random folder per picture; the key does not contain the picture id, the provider id or the file name.
        String key = InMemoryImageStorage.keyOf(small);
        assertThat(key).doesNotContain(read(body, "$.id")).doesNotContain(f.providerId()).doesNotContain("picture");
        assertThat(storage.fileCount()).isEqualTo(3);
        String baseKey = jdbc.queryForObject("select base_key from image where id = ?::uuid", String.class, read(body, "$.id"));
        assertThat(key).startsWith(baseKey + "/");
    }

    @Test
    void theCacheControlHeaderIsSetByTheR2Storage() {
        // The header lives in R2ImageStorage (tested against a loopback server in R2ImageStorageTest); the key names are public.
        assertThat(com.kursbul.api.client.R2ImageStorage.CACHE_CONTROL).isEqualTo("public, max-age=31536000, immutable");
    }

    @Test
    void theLogoKeepsTransparencyAsPngAndAReplacementDeletesTheOldFiles() throws Exception {
        Fx f = fixture();
        String url = f.base() + "/logo";
        String first = ok(upload(HttpMethod.PUT, url, f.owner(), "file", "logo.png", TestImages.png(TestImages.halfTransparent(700, 400))), 200);
        assertThat(read(first, "$.urls.small")).endsWith("/128.png");
        assertThat(read(first, "$.urls.medium")).endsWith("/256.png");
        assertThat(read(first, "$.urls.large")).endsWith("/512.png");
        assertThat(storage.contentType(InMemoryImageStorage.keyOf(read(first, "$.urls.small")))).isEqualTo("image/png");
        assertThat(TestImages.read(storage.file(InMemoryImageStorage.keyOf(read(first, "$.urls.small")))).getColorModel().hasAlpha()).isTrue();
        String oldBase = jdbc.queryForObject("select base_key from image where id = ?::uuid", String.class, read(first, "$.id"));

        String second = ok(upload(HttpMethod.PUT, url, f.owner(), photo()), 200);
        assertThat(read(second, "$.id")).isNotEqualTo(read(first, "$.id"));
        assertThat(read(second, "$.urls.small")).endsWith("/128.jpg");
        assertThat(count("select count(*) from image where provider_id = ?::uuid and kind = 'PROVIDER_LOGO'", UUID.fromString(f.providerId()))).isEqualTo(1);
        // The old files are queued, not deleted inside the request.
        assertThat(count("select count(*) from image_deletion where key_prefix = ?", oldBase + "/")).isEqualTo(1);
        // The provider answer shows the new logo, and no cover yet.
        String provider = mvc.perform(authed(getReq(f.base()), f.owner().token())).andReturn().getResponse().getContentAsString();
        assertThat(read(provider, "$.logo.id")).isEqualTo(read(second, "$.id"));
        assertThat((Object) JsonPath.read(provider, "$.cover")).isNull();
        assertThat(logRows(f.providerId(), "IMAGE_ADDED")).isEqualTo(2);
        assertThat(logRows(f.providerId(), "IMAGE_REMOVED")).isEqualTo(1);
    }

    @Test
    void theCoverIsAlwaysJpegAndCanBeDeleted() throws Exception {
        Fx f = fixture();
        String body = ok(upload(HttpMethod.PUT, f.base() + "/cover", f.owner(), "file", "cover.png", TestImages.png(TestImages.halfTransparent(900, 300))), 200);
        assertThat(read(body, "$.urls.small")).endsWith("/320.jpg");
        assertThat(read(body, "$.urls.large")).endsWith("/1600.jpg");
        String provider = mvc.perform(authed(getReq(f.base()), f.owner().token())).andReturn().getResponse().getContentAsString();
        assertThat(read(provider, "$.cover.id")).isEqualTo(read(body, "$.id"));
        assertThat(mvc.perform(authed(deleteReq(f.base() + "/cover"), f.owner().token())).andReturn().getResponse().getStatus()).isEqualTo(204);
        assertThat(count("select count(*) from image where provider_id = ?::uuid", UUID.fromString(f.providerId()))).isZero();
        assertThat(mvc.perform(authed(deleteReq(f.base() + "/cover"), f.owner().token())).andReturn().getResponse().getStatus()).isEqualTo(404);
        assertThat(logRows(f.providerId(), "IMAGE_REMOVED")).isEqualTo(1);
    }

    // ---------------------------------------------------------------- limit and order

    @Test
    void theNinthPhotoIsRefusedAndTheOrderCanBeChanged() throws Exception {
        Fx f = fixture();
        String url = f.base() + "/courses/" + f.courseId() + "/photos";
        List<String> ids = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            ids.add(addCoursePhoto(f, f.owner()));
        }
        assertThat(courseIdsInOrder(f)).containsExactlyElementsOf(ids);
        int files = storage.fileCount();
        MvcResult ninth = upload(HttpMethod.POST, url, f.owner(), photo());
        assertThat(ninth.getResponse().getStatus()).isEqualTo(409);
        assertThat(read(ninth.getResponse().getContentAsString(), "$.code")).isEqualTo("PHOTO_LIMIT");
        assertThat(storage.fileCount()).as("nothing was written for the refused photo").isEqualTo(files);

        List<String> reversed = new ArrayList<>(ids);
        Collections.reverse(reversed);
        String order = "{\"imageIds\":[" + String.join(",", reversed.stream().map(i -> "\"" + i + "\"").toList()) + "]}";
        MvcResult put = mvc.perform(authed(putJson(url + "/order", order), f.owner().token())).andReturn();
        assertThat(JsonPath.<List<String>>read(ok(put, 200), "$[*].id")).containsExactlyElementsOf(reversed);
        assertThat(courseIdsInOrder(f)).containsExactlyElementsOf(reversed);
        assertThat(logRows(f.providerId(), "IMAGE_REORDERED")).isEqualTo(1);

        // Deleting one makes room, and the new photo goes to the end.
        assertThat(mvc.perform(authed(deleteReq(url + "/" + ids.get(3)), f.owner().token())).andReturn().getResponse().getStatus()).isEqualTo(204);
        String added = addCoursePhoto(f, f.owner());
        List<String> expected = new ArrayList<>(reversed);
        expected.remove(ids.get(3));
        expected.add(added);
        assertThat(courseIdsInOrder(f)).containsExactlyElementsOf(expected);
        assertThat(count("select count(*) from image where course_id = ?::uuid", UUID.fromString(f.courseId()))).isEqualTo(8);
    }

    @Test
    void anOrderThatDoesNotListEveryPhotoExactlyOnceIsRefused() throws Exception {
        Fx f = fixture();
        String url = f.base() + "/courses/" + f.courseId() + "/photos/order";
        String a = addCoursePhoto(f, f.owner());
        String b = addCoursePhoto(f, f.owner());
        for (String ids : List.of("[]", "[\"" + a + "\"]", "[\"" + a + "\",\"" + a + "\"]", "[\"" + a + "\",\"" + b + "\",\"" + UUID.randomUUID() + "\"]",
                "[\"" + a + "\",\"" + UUID.randomUUID() + "\"]")) {
            MvcResult r = mvc.perform(authed(putJson(url, "{\"imageIds\":" + ids + "}"), f.owner().token())).andReturn();
            assertThat(r.getResponse().getStatus()).as(ids).isEqualTo(400);
            assertThat(read(r.getResponse().getContentAsString(), "$.code")).as(ids).isEqualTo("INVALID_IMAGE_ORDER");
        }
        assertThat(mvc.perform(authed(putJson(url, "{}"), f.owner().token())).andReturn().getResponse().getStatus()).isEqualTo(400);
        assertThat(courseIdsInOrder(f)).containsExactly(a, b);
    }

    @Test
    void venuePhotosHaveTheSameLimitAndOrder() throws Exception {
        Fx f = fixture();
        String url = f.base() + "/locations/" + f.locationId() + "/photos";
        List<String> ids = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            ids.add(read(ok(upload(HttpMethod.POST, url, f.owner(), photo()), 201), "$.id"));
        }
        MvcResult ninth = upload(HttpMethod.POST, url, f.owner(), photo());
        assertThat(ninth.getResponse().getStatus()).isEqualTo(409);
        assertThat(read(ninth.getResponse().getContentAsString(), "$.code")).isEqualTo("PHOTO_LIMIT");
        List<String> reversed = new ArrayList<>(ids);
        Collections.reverse(reversed);
        String order = "{\"imageIds\":[" + String.join(",", reversed.stream().map(i -> "\"" + i + "\"").toList()) + "]}";
        assertThat(JsonPath.<List<String>>read(ok(mvc.perform(authed(putJson(url + "/order", order), f.owner().token())).andReturn(), 200), "$[*].id"))
                .containsExactlyElementsOf(reversed);
        // The owner sees them, in order, in the venue answer.
        String venue = mvc.perform(authed(getReq(f.base() + "/locations/" + f.locationId()), f.owner().token())).andReturn().getResponse().getContentAsString();
        assertThat(JsonPath.<List<String>>read(venue, "$.photos[*].id")).containsExactlyElementsOf(reversed);
        String list = mvc.perform(authed(getReq(f.base() + "/locations"), f.owner().token())).andReturn().getResponse().getContentAsString();
        assertThat(JsonPath.<List<String>>read(list, "$[0].photos[*].id")).containsExactlyElementsOf(reversed);
        assertThat(mvc.perform(authed(deleteReq(url + "/" + ids.get(0)), f.owner().token())).andReturn().getResponse().getStatus()).isEqualTo(204);
        assertThat(logRows(f.providerId(), "IMAGE_REMOVED")).isEqualTo(1);
    }

    // ---------------------------------------------------------------- guards

    @Test
    void staffMayManageCoursePhotosButNotTheLogoCoverOrVenuePhotos() throws Exception {
        Fx f = fixture();
        String photo = addCoursePhoto(f, f.staff());
        String course = f.base() + "/courses/" + f.courseId() + "/photos";
        assertThat(mvc.perform(authed(putJson(course + "/order", "{\"imageIds\":[\"" + photo + "\"]}"), f.staff().token())).andReturn().getResponse().getStatus()).isEqualTo(200);
        assertThat(mvc.perform(authed(deleteReq(course + "/" + photo), f.staff().token())).andReturn().getResponse().getStatus()).isEqualTo(204);

        for (MvcResult r : List.of(upload(HttpMethod.PUT, f.base() + "/logo", f.staff(), photo()), upload(HttpMethod.PUT, f.base() + "/cover", f.staff(), photo()),
                upload(HttpMethod.POST, f.base() + "/locations/" + f.locationId() + "/photos", f.staff(), photo()))) {
            assertThat(r.getResponse().getStatus()).isEqualTo(403);
            assertThat(read(r.getResponse().getContentAsString(), "$.code")).isEqualTo("OWNER_ONLY");
        }
        assertThat(mvc.perform(authed(deleteReq(f.base() + "/logo"), f.staff().token())).andReturn().getResponse().getStatus()).isEqualTo(403);
        assertThat(mvc.perform(authed(putJson(f.base() + "/locations/" + f.locationId() + "/photos/order", "{\"imageIds\":[]}"), f.staff().token())).andReturn()
                .getResponse().getStatus()).isEqualTo(403);
        assertThat(count("select count(*) from image where provider_id = ?::uuid", UUID.fromString(f.providerId()))).isZero();
    }

    @Test
    void outsidersAreRefusedAndAnAdminMayAct() throws Exception {
        Fx f = fixture();
        Login outsider = manager();
        Login user = plainUser();
        String course = f.base() + "/courses/" + f.courseId() + "/photos";
        for (Login who : List.of(outsider, user)) {
            assertThat(upload(HttpMethod.POST, course, who, photo()).getResponse().getStatus()).isEqualTo(403);
            assertThat(upload(HttpMethod.PUT, f.base() + "/logo", who, photo()).getResponse().getStatus()).isEqualTo(403);
            assertThat(upload(HttpMethod.POST, f.base() + "/locations/" + f.locationId() + "/photos", who, photo()).getResponse().getStatus()).isEqualTo(403);
        }
        assertThat(mvc.perform(multipart(HttpMethod.POST, course).file(new MockMultipartFile("file", "a.jpg", "image/jpeg", photo()))).andReturn()
                .getResponse().getStatus()).isEqualTo(401);
        assertThat(storage.fileCount()).isZero();
        Login admin = admin();
        assertThat(upload(HttpMethod.POST, course, admin, photo()).getResponse().getStatus()).isEqualTo(201);
        assertThat(upload(HttpMethod.PUT, f.base() + "/logo", admin, photo()).getResponse().getStatus()).isEqualTo(200);
    }

    @Test
    void aPictureIdOfAnotherCourseOrProviderIs404() throws Exception {
        Fx f = fixture();
        Fx other = fixture();
        String mine = addCoursePhoto(f, f.owner());
        String theirs = addCoursePhoto(other, other.owner());
        String course = f.base() + "/courses/" + f.courseId() + "/photos";
        assertThat(mvc.perform(authed(deleteReq(course + "/" + theirs), f.owner().token())).andReturn().getResponse().getStatus()).isEqualTo(404);
        assertThat(mvc.perform(authed(deleteReq(course + "/" + UUID.randomUUID()), f.owner().token())).andReturn().getResponse().getStatus()).isEqualTo(404);
        MvcResult order = mvc.perform(authed(putJson(course + "/order", "{\"imageIds\":[\"" + theirs + "\"]}"), f.owner().token())).andReturn();
        assertThat(order.getResponse().getStatus()).isEqualTo(400);
        // My course with the other provider's course id: 404; the other provider's id: 403.
        assertThat(upload(HttpMethod.POST, f.base() + "/courses/" + other.courseId() + "/photos", f.owner(), photo()).getResponse().getStatus()).isEqualTo(404);
        assertThat(upload(HttpMethod.POST, other.base() + "/courses/" + other.courseId() + "/photos", f.owner(), photo()).getResponse().getStatus()).isEqualTo(403);
        assertThat(upload(HttpMethod.POST, f.base() + "/locations/" + other.locationId() + "/photos", f.owner(), photo()).getResponse().getStatus()).isEqualTo(404);
        assertThat(count("select count(*) from image where id = ?::uuid", theirs)).isEqualTo(1);
        assertThat(courseIdsInOrder(f)).containsExactly(mine);
    }

    @Test
    void anArchivedCourseCannotChangeItsPhotos() throws Exception {
        Fx f = fixture();
        String photo = addCoursePhoto(f, f.owner());
        courseAction(f.owner(), f.providerId(), f.courseId(), "archive", 200);
        String url = f.base() + "/courses/" + f.courseId() + "/photos";
        MvcResult add = upload(HttpMethod.POST, url, f.owner(), photo());
        assertThat(add.getResponse().getStatus()).isEqualTo(409);
        assertThat(read(add.getResponse().getContentAsString(), "$.code")).isEqualTo("COURSE_ARCHIVED");
        assertThat(mvc.perform(authed(deleteReq(url + "/" + photo), f.owner().token())).andReturn().getResponse().getStatus()).isEqualTo(409);
    }

    // ---------------------------------------------------------------- bad uploads

    @Test
    void badFilesAreRefusedWithTheRightStatusAndNothingIsStored() throws Exception {
        Fx f = fixture();
        String url = f.base() + "/courses/" + f.courseId() + "/photos";
        MvcResult text = upload(HttpMethod.POST, url, f.owner(), "file", "photo.jpg", "this is not a picture".getBytes());
        assertThat(text.getResponse().getStatus()).isEqualTo(415);
        assertThat(read(text.getResponse().getContentAsString(), "$.code")).isEqualTo("UNSUPPORTED_IMAGE_TYPE");
        MvcResult svg = upload(HttpMethod.POST, url, f.owner(), "file", "photo.png", "<svg xmlns='http://www.w3.org/2000/svg'/>".getBytes());
        assertThat(svg.getResponse().getStatus()).isEqualTo(415);
        MvcResult gif = upload(HttpMethod.POST, url, f.owner(), "file", "photo.jpg", "GIF89a\u0001\u0000\u0001\u0000\u0080\u0000\u0000".getBytes(java.nio.charset.StandardCharsets.ISO_8859_1));
        assertThat(gif.getResponse().getStatus()).isEqualTo(415);

        MvcResult broken = upload(HttpMethod.POST, url, f.owner(), "file", "photo.jpg", java.util.Arrays.copyOf(photo(), 60));
        assertThat(broken.getResponse().getStatus()).isEqualTo(400);
        assertThat(read(broken.getResponse().getContentAsString(), "$.code")).isEqualTo("INVALID_IMAGE");

        // A small file with a huge picture inside (a decompression bomb): refused before it is decoded.
        MvcResult bomb = upload(HttpMethod.POST, url, f.owner(), "file", "photo.png", TestImages.png(new BufferedImage(11_000, 1, BufferedImage.TYPE_BYTE_BINARY)));
        assertThat(bomb.getResponse().getStatus()).isEqualTo(400);
        assertThat(read(bomb.getResponse().getContentAsString(), "$.code")).isEqualTo("IMAGE_TOO_LARGE");

        MvcResult empty = upload(HttpMethod.POST, url, f.owner(), "file", "photo.jpg", new byte[0]);
        assertThat(empty.getResponse().getStatus()).isEqualTo(400);
        assertThat(read(empty.getResponse().getContentAsString(), "$.code")).isEqualTo("FILE_REQUIRED");
        MvcResult wrongPart = upload(HttpMethod.POST, url, f.owner(), "picture", "photo.jpg", photo());
        assertThat(wrongPart.getResponse().getStatus()).isEqualTo(400);
        assertThat(read(wrongPart.getResponse().getContentAsString(), "$.code")).isEqualTo("FILE_REQUIRED");

        assertThat(storage.fileCount()).isZero();
        assertThat(count("select count(*) from image where course_id = ?::uuid", UUID.fromString(f.courseId()))).isZero();
    }

    @Test
    void moreThanTenMegabytesIs413() throws Exception {
        Fx f = fixture();
        byte[] big = new byte[10 * 1024 * 1024 + 1];
        System.arraycopy(photo(), 0, big, 0, 100);
        MvcResult r = upload(HttpMethod.POST, f.base() + "/courses/" + f.courseId() + "/photos", f.owner(), big);
        assertThat(r.getResponse().getStatus()).isEqualTo(413);
        assertThat(read(r.getResponse().getContentAsString(), "$.code")).isEqualTo("FILE_TOO_LARGE");
        assertThat(storage.fileCount()).isZero();
    }

    @Test
    void aJpegWithAGpsPositionIsStoredWithoutItAndUpright() throws Exception {
        Fx f = fixture();
        byte[] original = TestImages.jpegWithExif(TestImages.quadrants(96, 64), 6);
        String body = ok(upload(HttpMethod.POST, f.base() + "/courses/" + f.courseId() + "/photos", f.owner(), original), 201);
        assertThat(JsonPath.<Integer>read(body, "$.width")).isEqualTo(64); // rotated: the 96 x 64 picture is stored 64 x 96
        assertThat(JsonPath.<Integer>read(body, "$.height")).isEqualTo(96);
        for (String size : List.of("small", "medium", "large")) {
            byte[] stored = storage.file(InMemoryImageStorage.keyOf(read(body, "$.urls." + size)));
            assertThat(TestImages.hasApp1(stored)).isFalse();
            assertThat(TestImages.contains(stored, TestImages.EXIF_MARKER)).isFalse();
        }
    }

    // ---------------------------------------------------------------- storage problems

    @Test
    void withoutAStorageUploadsAnswer503AndDeletesStillWork() throws Exception {
        Fx f = fixture();
        String photo = addCoursePhoto(f, f.owner());
        storage.available = false;
        for (MvcResult r : List.of(upload(HttpMethod.POST, f.base() + "/courses/" + f.courseId() + "/photos", f.owner(), photo()),
                upload(HttpMethod.PUT, f.base() + "/logo", f.owner(), photo()), upload(HttpMethod.PUT, f.base() + "/cover", f.owner(), photo()),
                upload(HttpMethod.POST, f.base() + "/locations/" + f.locationId() + "/photos", f.owner(), photo()))) {
            assertThat(r.getResponse().getStatus()).isEqualTo(503);
            assertThat(read(r.getResponse().getContentAsString(), "$.code")).isEqualTo("IMAGES_NOT_CONFIGURED");
        }
        // Everything else works: reading the course, and removing a photo (its files are queued).
        assertThat(courseIdsInOrder(f)).containsExactly(photo);
        assertThat(mvc.perform(authed(deleteReq(f.base() + "/courses/" + f.courseId() + "/photos/" + photo), f.owner().token())).andReturn()
                .getResponse().getStatus()).isEqualTo(204);
    }

    @Test
    void aFailingStorageAnswers502AndQueuesWhatWasWritten() throws Exception {
        Fx f = fixture();
        storage.failOnPutNumber = 2; // the second of three files fails: one file is left behind
        MvcResult r = upload(HttpMethod.POST, f.base() + "/courses/" + f.courseId() + "/photos", f.owner(), photo());
        assertThat(r.getResponse().getStatus()).isEqualTo(502);
        assertThat(read(r.getResponse().getContentAsString(), "$.code")).isEqualTo("IMAGE_STORAGE_FAILED");
        assertThat(count("select count(*) from image where course_id = ?::uuid", UUID.fromString(f.courseId()))).isZero();
        assertThat(storage.fileCount()).isEqualTo(1);
        String prefix = storage.keys().get(0).substring(0, storage.keys().get(0).lastIndexOf('/') + 1);
        assertThat(count("select count(*) from image_deletion where key_prefix = ?", prefix)).isEqualTo(1);
    }

    @Test
    void aRowThatCannotBeSavedLeavesTheFilesQueuedForDeletion() throws Exception {
        Fx f = fixture();
        // A trigger that refuses the insert makes the row fail after the files are written (the order of the pipeline).
        jdbc.execute("create or replace function fail_image_insert() returns trigger language plpgsql as $$ begin raise exception 'no'; end $$");
        jdbc.execute("create trigger trg_fail_image_insert before insert on image for each row execute function fail_image_insert()");
        try {
            MvcResult r = upload(HttpMethod.POST, f.base() + "/courses/" + f.courseId() + "/photos", f.owner(), photo());
            assertThat(r.getResponse().getStatus()).isEqualTo(500);
        } finally {
            jdbc.execute("drop trigger trg_fail_image_insert on image");
            jdbc.execute("drop function fail_image_insert()");
        }
        assertThat(storage.fileCount()).isEqualTo(3);
        String key = storage.keys().get(0);
        String prefix = key.substring(0, key.lastIndexOf('/') + 1);
        assertThat(count("select count(*) from image_deletion where key_prefix = ?", prefix)).isEqualTo(1);
        assertThat(count("select count(*) from image where course_id = ?::uuid", UUID.fromString(f.courseId()))).isZero();
    }

    // ---------------------------------------------------------------- activity log

    @Test
    void addingAndRemovingArePartOfTheActivityLogWithoutKeysOrFileNames() throws Exception {
        Fx f = fixture();
        String photo = addCoursePhoto(f, f.staff());
        assertThat(mvc.perform(authed(deleteReq(f.base() + "/courses/" + f.courseId() + "/photos/" + photo), f.owner().token())).andReturn()
                .getResponse().getStatus()).isEqualTo(204);
        assertThat(logRows(f.providerId(), "IMAGE_ADDED")).isEqualTo(1);
        assertThat(logRows(f.providerId(), "IMAGE_REMOVED")).isEqualTo(1);
        String history = mvc.perform(authed(getReq(f.base() + "/activity?size=50"), f.owner().token())).andReturn().getResponse().getContentAsString();
        assertThat(history).contains("IMAGE_ADDED").contains("IMAGE_REMOVED").doesNotContain("img/").doesNotContain("picture.jpg");
        String details = jdbc.queryForObject("select string_agg(details::text, ' ') from activity_log where provider_id = ?::uuid and action like 'IMAGE_%'",
                String.class, UUID.fromString(f.providerId()));
        assertThat(details).doesNotContain("img/").doesNotContain("picture.jpg");
    }
}
