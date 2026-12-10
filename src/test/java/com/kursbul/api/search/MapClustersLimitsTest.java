package com.kursbul.api.search;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import com.kursbul.api.support.SearchTestBase;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MvcResult;

/**
 * The limits of the map clusters (doc 18 "Map clusters"). Own context with a tiny cluster cap (2; the real one is 500) and a low per-IP rate
 * limit shared with the map (bucket {@code map-ip}). The rate limit test runs last because it uses up the budget of the IP.
 */
@TestPropertySource(properties = {
        "kursbul.map.max-clusters=2",
        "kursbul.rate-limit.map-per-ip=10"})
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class MapClustersLimitsTest extends SearchTestBase {

    private Map<String, Object> venueCourse(String name, String venueId) {
        Map<String, Object> m = courseBody("SPORTS", name);
        m.put("locationMode", "VENUE");
        m.put("locationId", venueId);
        return m;
    }

    @Test
    @Order(1)
    void moreClustersThanTheCapAreCutSmallestFirstAndSaidSo() throws Exception {
        String tag = newTag();
        Login owner = manager();
        String provider = createProviderNamed(owner, "CLUB", tag + " Cok Kume Kulubu");
        int district = districtId(34, 0);
        // Three venues about 0.5 degrees apart (three cells at zoom 8) with 1, 2 and 3 courses.
        for (int i = 0; i < 3; i++) {
            String venue = venueShown(owner, provider, district, 40.95 + i * 0.12, 28.8 + i * 0.12, true, i == 0, "ADDR-" + i + tag, "HALL-" + i + tag);
            for (int k = 0; k <= i; k++) {
                publish(owner, provider, venueCourse(tag + " Kurs " + i + "-" + k, venue));
            }
        }
        String url = "/api/v1/courses/map/clusters?q=" + tag;
        String body = publicOk(url + "&zoom=16");
        assertThat(JsonPath.<Integer>read(body, "$.clusterCount")).isEqualTo(2);
        assertThat(JsonPath.<List<Integer>>read(body, "$.clusters[*].courseCount")).containsExactly(3, 2);
        assertThat(JsonPath.<Integer>read(body, "$.courseCount")).isEqualTo(5);
        assertThat(JsonPath.<Integer>read(body, "$.venueCount")).isEqualTo(2);
        assertThat(JsonPath.<Boolean>read(body, "$.truncated")).isTrue();
        // Merged into one cell nothing is cut.
        String one = publicOk(url + "&zoom=0");
        assertThat(JsonPath.<Integer>read(one, "$.clusterCount")).isEqualTo(1);
        assertThat(JsonPath.<Integer>read(one, "$.courseCount")).isEqualTo(6);
        assertThat(JsonPath.<Boolean>read(one, "$.truncated")).isFalse();
    }

    @Test
    @Order(2)
    void clustersAndTheMapShareTheOneRateLimitBucket() throws Exception {
        int ok = 0;
        MvcResult last = null;
        for (int i = 0; i < 14; i++) {
            last = publicGet("/api/v1/courses/map/clusters?q=" + newTag() + "&zoom=8");
            if (last.getResponse().getStatus() == 429) {
                break;
            }
            assertThat(last.getResponse().getStatus()).isEqualTo(200);
            ok++;
        }
        assertThat(last.getResponse().getStatus()).isEqualTo(429);
        assertThat(ok).isLessThanOrEqualTo(10);
        assertThat(read(last.getResponse().getContentAsString(), "$.code")).isEqualTo("TOO_MANY_REQUESTS");
        assertThat(last.getResponse().getHeader("Retry-After")).isNotBlank();
        // Same bucket: the map is limited now too, the search is not.
        assertThat(status("/api/v1/courses/map?q=" + newTag() + "&districtId=" + districtId(34, 0))).isEqualTo(429);
        assertThat(status("/api/v1/courses/search?q=" + newTag())).isEqualTo(200);
    }
}
