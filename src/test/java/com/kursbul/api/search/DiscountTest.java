package com.kursbul.api.search;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import com.jayway.jsonpath.JsonPath;
import com.kursbul.api.support.SearchTestBase;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;

/**
 * Course discount (doc 16 section on the discount, doc 18 filter and card fields): the three fields, the three error codes, the
 * discounted price, an ended discount, the activity row, the {@code discounted=true} filter, and the price filter and price sort on the
 * discounted price. Display only, no payment.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class DiscountTest extends SearchTestBase {

    private static final String TAG = newTag();

    private Login owner;
    private String providerId;
    private final Map<String, String> ids = new LinkedHashMap<>();

    @BeforeEach
    void fixture() throws Exception {
        if (owner != null) {
            return;
        }
        owner = manager();
        providerId = createProviderNamed(owner, "CLUB", TAG + " Kulüp");
        venue(owner, providerId, districtId(34, 0), 40.99, 29.03, true, true, null, "ADDR", "HALL");
        ids.put("PERCENT", publish(owner, providerId, paid("PERCENT20", 100, "PERCENT", 20, null)));
        ids.put("AMOUNT", publish(owner, providerId, paid("AMOUNT30", 100, "AMOUNT", 30, null)));
        ids.put("PLAIN", publish(owner, providerId, paid("PLAIN", 90, null, null, null)));
        ids.put("ENDED", publish(owner, providerId, paid("ENDED", 100, "PERCENT", 50, LocalDate.now().minusDays(3).toString())));
        ids.put("FREE", publish(owner, providerId, courseBody("ART", TAG + " FREE")));
    }

    private Map<String, Object> paid(String label, int price, String type, Object value, String endsAt) {
        Map<String, Object> b = courseBody("ART", TAG + " " + label);
        b.put("free", false);
        b.put("priceAmount", price);
        b.put("billingPeriod", "MONTHLY");
        if (type != null) {
            b.put("discountType", type);
            b.put("discountValue", value);
        }
        if (endsAt != null) {
            b.put("discountEndsAt", endsAt);
        }
        return b;
    }

    private String coursesUrl() {
        return "/api/v1/providers/" + providerId + "/courses";
    }

    private MvcResult create(Map<String, Object> body) throws Exception {
        return postAs(owner, coursesUrl(), toJson(body));
    }

    private void assertRejected(Map<String, Object> body, String code) throws Exception {
        MvcResult r = create(body);
        assertThat(r.getResponse().getStatus()).as(r.getResponse().getContentAsString()).isEqualTo(400);
        assertThat(read(r.getResponse().getContentAsString(), "$.code")).isEqualTo(code);
    }

    private String course(String key) throws Exception {
        MvcResult r = mvc.perform(authed(get(coursesUrl() + "/" + ids.get(key)), owner.token())).andReturn();
        assertThat(r.getResponse().getStatus()).isEqualTo(200);
        return r.getResponse().getContentAsString();
    }

    private static double num(String json, String path) {
        return ((Number) JsonPath.read(json, path)).doubleValue();
    }

    private List<String> search(String... kv) throws Exception {
        var b = get("/api/v1/courses/search").param("q", TAG).param("online", "true");
        for (int i = 0; i < kv.length; i += 2) {
            b.param(kv[i], kv[i + 1]);
        }
        MvcResult r = mvc.perform(b).andReturn();
        assertThat(r.getResponse().getStatus()).as(r.getResponse().getContentAsString()).isEqualTo(200);
        List<String> names = itemNames(r.getResponse().getContentAsString());
        return names.stream().map(n -> n.substring(TAG.length() + 1)).toList();
    }

    @Test
    void thePercentAndTheAmountDiscountGiveTheDiscountedPrice() throws Exception {
        String percent = course("PERCENT");
        assertThat(read(percent, "$.discountType")).isEqualTo("PERCENT");
        assertThat(num(percent, "$.discountValue")).isEqualTo(20.0);
        assertThat(num(percent, "$.discountedPriceAmount")).isEqualTo(80.0);
        assertThat(read(percent, "$.hasActiveDiscount")).isEqualTo("true");
        assertThat(num(course("AMOUNT"), "$.discountedPriceAmount")).isEqualTo(70.0);
        String plain = course("PLAIN");
        assertThat(read(plain, "$.hasActiveDiscount")).isEqualTo("false");
        assertThat(JsonPath.<Object>read(plain, "$.discountedPriceAmount")).isNull();
    }

    @Test
    void theThreeErrorCodes() throws Exception {
        // Free course.
        Map<String, Object> free = courseBody("ART", TAG + " x");
        free.put("discountType", "PERCENT");
        free.put("discountValue", 10);
        assertRejected(free, "DISCOUNT_ON_FREE_COURSE");
        // Type without value, value without type, an end date alone.
        Map<String, Object> noValue = paid("x", 100, null, null, null);
        noValue.put("discountType", "PERCENT");
        assertRejected(noValue, "DISCOUNT_INCONSISTENT");
        Map<String, Object> noType = paid("x", 100, null, null, null);
        noType.put("discountValue", 10);
        assertRejected(noType, "DISCOUNT_INCONSISTENT");
        assertRejected(paid("x", 100, null, null, "2030-01-01"), "DISCOUNT_INCONSISTENT");
        // Out of range values.
        assertRejected(paid("x", 100, "PERCENT", 0, null), "INVALID_DISCOUNT");
        assertRejected(paid("x", 100, "PERCENT", 100, null), "INVALID_DISCOUNT");
        assertRejected(paid("x", 100, "AMOUNT", 0, null), "INVALID_DISCOUNT");
        assertRejected(paid("x", 100, "AMOUNT", 100, null), "INVALID_DISCOUNT");
        assertRejected(paid("x", 100, "AMOUNT", 150, null), "INVALID_DISCOUNT");
        // An unknown type is a malformed request.
        MvcResult r = create(paid("x", 100, "HALF", 10, null));
        assertThat(r.getResponse().getStatus()).isEqualTo(400);
    }

    @Test
    void anEndedDiscountIsNotActiveAndNotInTheDiscountedFilter() throws Exception {
        String ended = course("ENDED");
        assertThat(read(ended, "$.hasActiveDiscount")).isEqualTo("false");
        assertThat(read(ended, "$.discountType")).isEqualTo("PERCENT");
        assertThat(search("discounted", "true")).containsExactlyInAnyOrder("PERCENT20", "AMOUNT30");
    }

    @Test
    void searchCardsCarryTheDiscountAndThePriceFilterAndSortUseIt() throws Exception {
        MvcResult r = mvc.perform(get("/api/v1/courses/search").param("q", TAG).param("online", "true").param("discounted", "true")).andReturn();
        String json = r.getResponse().getContentAsString();
        String item = "$.items[?(@.name=='" + TAG + " PERCENT20')]";
        assertThat(JsonPath.<List<Boolean>>read(json, item + ".hasActiveDiscount").get(0)).isTrue();
        assertThat(JsonPath.<List<String>>read(json, item + ".discountType").get(0)).isEqualTo("PERCENT");
        assertThat(JsonPath.<List<Number>>read(json, item + ".discountedPriceAmount").get(0).doubleValue()).isEqualTo(80.0);
        assertThat(JsonPath.<List<Number>>read(json, item + ".monthlyPrice").get(0).doubleValue()).isEqualTo(80.0);

        // The price filter sees the discounted price: 100 with 20 percent off is 80, so it passes a 85 ceiling, the plain 90 does not.
        assertThat(search("maxPrice", "85", "free", "false")).containsExactlyInAnyOrder("PERCENT20", "AMOUNT30");
        assertThat(search("minPrice", "75", "maxPrice", "95", "free", "false")).containsExactlyInAnyOrder("PERCENT20", "PLAIN");
        // The ended discount is the full price again.
        assertThat(search("minPrice", "95", "free", "false")).containsExactly("ENDED");
        // Price sort follows the same figure: 70, 80, 90, 100.
        List<String> order = search("sort", "PRICE", "free", "false");
        assertThat(order).containsExactly("AMOUNT30", "PERCENT20", "PLAIN", "ENDED");
    }

    @Test
    void changingTheDiscountWritesAnActivityRowWithoutValues() throws Exception {
        Map<String, Object> body = paid("CHANGE", 200, null, null, null);
        body.put("name", "Other course " + newTag());
        // Its own provider, so the search of this class (q = tag, which also matches the provider name) never sees it.
        Login other = manager();
        String otherProvider = createProviderNamed(other, "CLUB", "Other " + newTag());
        venue(other, otherProvider, districtId(34, 0), 40.99, 29.03, true, true, null, "ADDR", "HALL");
        String id = publish(other, otherProvider, body);
        String json = mvc.perform(authed(get("/api/v1/providers/" + otherProvider + "/courses/" + id), other.token())).andReturn().getResponse().getContentAsString();
        Map<String, Object> upd = new LinkedHashMap<>(body);
        upd.put("version", Integer.parseInt(read(json, "$.version")));
        upd.put("discountType", "AMOUNT");
        upd.put("discountValue", 37);
        MvcResult r = mvc.perform(authed(put("/api/v1/providers/" + otherProvider + "/courses/" + id).contentType(MediaType.APPLICATION_JSON).content(toJson(upd)), other.token()))
                .andReturn();
        assertThat(r.getResponse().getStatus()).as(r.getResponse().getContentAsString()).isEqualTo(200);
        assertThat(num(r.getResponse().getContentAsString(), "$.discountedPriceAmount")).isEqualTo(163.0);
        List<String> details = jdbc.queryForList("select details::text from activity_log where action = 'COURSE_DISCOUNT_CHANGED' "
                + "and target_id = ?::uuid", String.class, id);
        assertThat(details).hasSize(1);
        assertThat(details.get(0)).contains("discountType", "discountValue").doesNotContain("37");
    }
}
