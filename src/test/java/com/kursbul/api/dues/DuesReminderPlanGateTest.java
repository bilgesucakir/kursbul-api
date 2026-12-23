package com.kursbul.api.dues;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

import com.kursbul.api.service.dues.DuesReminderRunService;
import com.kursbul.api.support.MembershipTestBase;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;

/**
 * The dues reminders with the plan switch on (doc 33 section 17, doc 27): the free period and PRO have DUES, so the reminder may be set and the job sends;
 * after a downgrade (STARTER rules) reading the setting still works, setting and turning off are 403 PLAN_FEATURE_NOT_INCLUDED and the job sends nothing.
 */
class DuesReminderPlanGateTest extends MembershipTestBase {

    private static final LocalDate JAN_1 = LocalDate.of(2027, 1, 1);
    private static final LocalDate JAN_5 = LocalDate.of(2027, 1, 5);

    @Autowired
    private DuesReminderRunService service;

    @BeforeEach
    void switchEveryReminderOff() {
        jdbc.update("update course set dues_reminder_start_day = null, dues_reminder_end_day = null where dues_reminder_start_day is not null");
    }

    private MvcResult call(Login who, String method, String url, Object body) throws Exception {
        var b = request(HttpMethod.valueOf(method), url);
        if (body != null) {
            b.contentType(MediaType.APPLICATION_JSON).content(toJson(body));
        }
        return mvc.perform(authed(b, who.token())).andReturn();
    }

    private int status(MvcResult r) {
        return r.getResponse().getStatus();
    }

    @Test
    void theFreePeriodAndProMaySetAndSendButAStarterPlanMayOnlyRead() throws Exception {
        Org org = org();
        giveTrial(org.providerId(), "PRO"); // Pro in its free month (the store free trial)
        String reminder = "/api/v1/providers/" + org.providerId() + "/courses/";
        String course = course(org, "SPORTS", b -> {
            b.put("free", false);
            b.put("priceAmount", new BigDecimal("100"));
            b.put("billingPeriod", "MONTHLY");
            b.put("ageMin", 5);
            b.put("ageMax", 80);
        });
        String url = reminder + course + "/dues/reminder";
        String email = "dues-" + java.util.UUID.randomUUID() + "@example.test";
        String student = read(call(org.owner(), "POST", "/api/v1/providers/" + org.providerId() + "/students",
                Map.of("firstName", "Ece", "lastName", "Yilmaz", "birthDate", birthYearsAgo(30))).getResponse().getContentAsString(), "$.id");
        jdbc.update("update student set student_email = ? where id = ?::uuid", email, student);
        jdbc.update("insert into course_enrolment (id, course_id, student_id, start_date, source) values (gen_random_uuid(), ?::uuid, ?::uuid, '2026-06-01', 'MANUAL')",
                course, student);

        // Pro in its free month has the PRO entitlements.
        assertThat(status(call(org.owner(), "PUT", url, Map.of("startDay", 1, "endDay", 5)))).isEqualTo(200);
        service.run(JAN_1);
        assertThat(mail.duesReminders(email)).hasSize(1);

        // The free month is over and nothing is bought: STARTER has no DUES.
        endFreeMonth(org.providerId());
        assertThat(status(call(org.staff(), "GET", url, null))).isEqualTo(200);
        MvcResult put = call(org.owner(), "PUT", url, Map.of("startDay", 2, "endDay", 6));
        assertThat(status(put)).isEqualTo(403);
        assertThat(read(put.getResponse().getContentAsString(), "$.code")).isEqualTo("PLAN_FEATURE_NOT_INCLUDED");
        MvcResult delete = call(org.owner(), "DELETE", url, null);
        assertThat(status(delete)).isEqualTo(403);
        assertThat(read(delete.getResponse().getContentAsString(), "$.code")).isEqualTo("PLAN_FEATURE_NOT_INCLUDED");
        assertThat(read(call(org.owner(), "GET", url, null).getResponse().getContentAsString(), "$.startDay")).isEqualTo("1");

        service.run(JAN_5);
        assertThat(mail.duesReminders(email)).hasSize(1); // the last-day reminder is not sent while the plan lacks DUES

        // PRO again: the setting is still there and the job sends.
        giveMembership(org.providerId(), "PRO", "ACTIVE", 10, null);
        service.run(JAN_5);
        assertThat(mail.duesReminders(email)).hasSize(2);
        assertThat(status(call(org.owner(), "DELETE", url, null))).isEqualTo(204);
    }
}
