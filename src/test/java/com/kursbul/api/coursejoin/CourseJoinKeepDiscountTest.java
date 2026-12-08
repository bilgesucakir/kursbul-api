package com.kursbul.api.coursejoin;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** keepDiscountedPrice on a join accept (docs 31 and 33): the active discounted price becomes the enrolment's personal amount. */
class CourseJoinKeepDiscountTest extends CourseJoinTestBase {

    private String course(Org org, boolean withDiscount) throws Exception {
        return course(org, "SPORTS", b -> {
            b.put("free", false);
            b.put("priceAmount", new BigDecimal("200"));
            b.put("billingPeriod", "MONTHLY");
            b.put("ageMin", 5);
            b.put("ageMax", 80);
            if (withDiscount) {
                b.put("discountType", "PERCENT");
                b.put("discountValue", 25);
            }
        });
    }

    private String accept(Org org, String joinId, Object body) throws Exception {
        return ok(call(org.owner(), "POST", providerJoins(org) + "/" + joinId + "/accept", body), 200);
    }

    private BigDecimal personalAmount(String studentId) {
        return jdbc.queryForObject("select personal_amount from course_enrolment where student_id = ?::uuid", BigDecimal.class, studentId);
    }

    @Test
    void acceptWithTheFlagKeepsTheDiscountedPriceAndWithoutItNothing() throws Exception {
        Org org = org();
        String course = course(org, true);
        String code = enableCode(org, course);

        String keep = join(plainUser(), childJoin(code, "Ece", "Yilmaz"));
        String kept = accept(org, keep, Map.of("keepDiscountedPrice", true));
        assertThat(personalAmount(read(kept, "$.studentId"))).isEqualByComparingTo("150");
        assertThat(jdbc.queryForObject("select count(*) from activity_log where provider_id = ?::uuid and details::text like '%keptDiscountedPrice%'",
                Integer.class, org.providerId())).isEqualTo(1);

        String plain = join(plainUser(), childJoin(code, "Mert", "Kaya"));
        assertThat(personalAmount(read(accept(org, plain, Map.of("keepDiscountedPrice", false)), "$.studentId"))).isNull();
        String bare = join(plainUser(), childJoin(code, "Ayse", "Demir"));
        assertThat(personalAmount(read(accept(org, bare, null), "$.studentId"))).isNull();
    }

    @Test
    void acceptWithTheFlagButNoActiveDiscountIsRefusedAndTheJoinStaysPending() throws Exception {
        Org org = org();
        String course = course(org, false);
        String code = enableCode(org, course);
        Login user = plainUser();
        String id = join(user, childJoin(code, "Ece", "Yilmaz"));
        assertThat(errorCode(call(org.owner(), "POST", providerJoins(org) + "/" + id + "/accept", Map.of("keepDiscountedPrice", true)), 409))
                .isEqualTo("NO_ACTIVE_DISCOUNT");
        assertThat(joinStatus(user, id)).isEqualTo("PENDING");
        assertThat(jdbc.queryForObject("select count(*) from course_enrolment where course_id = ?::uuid", Integer.class, course)).isZero();
        // Without the flag the same join can still be accepted.
        accept(org, id, null);
        assertThat(joinStatus(user, id)).isEqualTo("ACCEPTED");
    }
}
