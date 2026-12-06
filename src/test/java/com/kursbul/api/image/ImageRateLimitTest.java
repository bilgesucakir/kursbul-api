package com.kursbul.api.image;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;

import com.kursbul.api.support.InMemoryImageStorage;
import com.kursbul.api.support.SearchTestBase;
import com.kursbul.api.support.TestImages;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MvcResult;

/** The upload limit per account (doc 25): all picture uploads of one account share one budget per hour. */
@TestPropertySource(properties = "kursbul.rate-limit.image-uploads-per-account-per-hour=3")
class ImageRateLimitTest extends SearchTestBase {

    @Autowired
    private InMemoryImageStorage storage;

    private MvcResult upload(HttpMethod method, String url, Login who, byte[] data) throws Exception {
        return mvc.perform(multipart(method, url).file(new MockMultipartFile("file", "p.jpg", "image/jpeg", data)).header("Authorization", "Bearer " + who.token())).andReturn();
    }

    @Test
    void theFourthUploadInAnHourIsRefusedAndOtherAccountsHaveTheirOwnBudget() throws Exception {
        storage.reset();
        Login owner = manager();
        Login other = manager();
        String p = createProviderNamed(owner, "CLUB", "Limit " + newTag());
        String q = createProviderNamed(other, "CLUB", "Limit2 " + newTag());
        byte[] jpeg = TestImages.jpeg(TestImages.quadrants(400, 300));
        assertThat(upload(HttpMethod.PUT, "/api/v1/providers/" + p + "/logo", owner, jpeg).getResponse().getStatus()).isEqualTo(200);
        assertThat(upload(HttpMethod.PUT, "/api/v1/providers/" + p + "/cover", owner, jpeg).getResponse().getStatus()).isEqualTo(200);
        assertThat(upload(HttpMethod.PUT, "/api/v1/providers/" + p + "/logo", owner, jpeg).getResponse().getStatus()).isEqualTo(200);
        int files = storage.fileCount();
        MvcResult limited = upload(HttpMethod.PUT, "/api/v1/providers/" + p + "/cover", owner, jpeg);
        assertThat(limited.getResponse().getStatus()).isEqualTo(429);
        assertThat(read(limited.getResponse().getContentAsString(), "$.code")).isEqualTo("TOO_MANY_REQUESTS");
        assertThat(limited.getResponse().getHeader("Retry-After")).isNotNull();
        assertThat(storage.fileCount()).as("a refused upload writes nothing").isEqualTo(files);
        assertThat(upload(HttpMethod.PUT, "/api/v1/providers/" + q + "/logo", other, jpeg).getResponse().getStatus()).isEqualTo(200);
    }
}
