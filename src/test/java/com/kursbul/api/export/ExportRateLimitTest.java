package com.kursbul.api.export;

import static org.assertj.core.api.Assertions.assertThat;

import com.kursbul.api.support.SearchTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MvcResult;

/** The export limit per account (doc 24): all three exports share one budget; refused requests do not use it. */
@TestPropertySource(properties = "kursbul.rate-limit.exports-per-account-per-hour=3")
class ExportRateLimitTest extends SearchTestBase {

    private MvcResult get(Login who, String url) throws Exception {
        return mvc.perform(authed(getReq(url), who.token())).andReturn();
    }

    @Test
    void theFourthExportInAnHourIsRefused() throws Exception {
        Login owner = manager();
        Login other = manager();
        String p = createProviderNamed(owner, "CLUB", "Limit " + newTag());
        String otherProvider = createProviderNamed(other, "CLUB", "Limit2 " + newTag());
        venue(owner, p, districtId(7, 0), centreLat(districtId(7, 0)), centreLng(districtId(7, 0)), true, true, null, "Test Sokak 1", "Hall");
        String course = publish(owner, p, courseBody("SPORTS", "Limit course"));
        String base = "/api/v1/providers/" + p;

        // Refused requests (no acknowledgement) are not counted.
        for (int i = 0; i < 5; i++) {
            assertThat(get(owner, base + "/courses/" + course + "/exports/applicants.xlsx").getResponse().getStatus()).isEqualTo(400);
        }
        assertThat(get(owner, base + "/courses/" + course + "/exports/applicants.xlsx?acknowledgeKvkk=true").getResponse().getStatus()).isEqualTo(200);
        assertThat(get(owner, base + "/exports/stats.xlsx").getResponse().getStatus()).isEqualTo(200);
        assertThat(get(owner, base + "/exports/summary.pdf").getResponse().getStatus()).isEqualTo(200);
        MvcResult limited = get(owner, base + "/exports/stats.xlsx");
        assertThat(limited.getResponse().getStatus()).isEqualTo(429);
        assertThat(read(limited.getResponse().getContentAsString(), "$.code")).isEqualTo("TOO_MANY_REQUESTS");
        assertThat(limited.getResponse().getHeader("Retry-After")).isNotNull();
        // Another account has its own budget.
        assertThat(get(other, "/api/v1/providers/" + otherProvider + "/exports/stats.xlsx").getResponse().getStatus()).isEqualTo(200);
    }
}
