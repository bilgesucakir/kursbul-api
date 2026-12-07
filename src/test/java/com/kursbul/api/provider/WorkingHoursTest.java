package com.kursbul.api.provider;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import org.springframework.test.web.servlet.result.MockMvcResultMatchers;

import com.jayway.jsonpath.JsonPath;
import com.kursbul.api.support.SearchTestBase;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;

/** Structured working hours of a provider (V32, doc 15): the 7 days, the public holiday flag, the rules, clearing, the public page. */
class WorkingHoursTest extends SearchTestBase {

    private static final String[] DAYS = {"MONDAY", "TUESDAY", "WEDNESDAY", "THURSDAY", "FRIDAY", "SATURDAY", "SUNDAY"};

    private static String open(String day, String from, String to) {
        return "{\"day\":\"" + day + "\",\"open\":true,\"opensAt\":\"" + from + "\",\"closesAt\":\"" + to + "\"}";
    }

    private static String closed(String day) {
        return "{\"day\":\"" + day + "\",\"open\":false}";
    }

    private static String hours(boolean holidaysClosed, String... days) {
        return "{\"days\":[" + String.join(",", days) + "],\"publicHolidaysClosed\":" + holidaysClosed + "}";
    }

    /** The first {@code openDays} days open from-to, the rest closed. */
    private static String week(int openDays, String from, String to, boolean holidaysClosed) {
        String[] d = new String[7];
        for (int i = 0; i < 7; i++) {
            d[i] = i < openDays ? open(DAYS[i], from, to) : closed(DAYS[i]);
        }
        return hours(holidaysClosed, d);
    }

    private static String body(String name, String workingHours) {
        String b = providerBody("CLUB", name);
        return workingHours == null ? b : b.substring(0, b.length() - 1) + ",\"workingHours\":" + workingHours + "}";
    }

    private static String note(String body, String text) {
        return body.substring(0, body.length() - 1) + ",\"workingHoursText\":\"" + text + "\"}";
    }

    private static String withVersion(String body, int version) {
        return body.substring(0, body.length() - 1) + ",\"version\":" + version + "}";
    }

    private String create(Login owner, String body) throws Exception {
        MvcResult r = postAs(owner, "/api/v1/providers", body);
        assertThat(r.getResponse().getStatus()).as(r.getResponse().getContentAsString()).isEqualTo(201);
        return r.getResponse().getContentAsString();
    }

    private void expectInvalid(Login who, String workingHours) throws Exception {
        mvc.perform(authed(postJson("/api/v1/providers", body("X", workingHours)), who.token()))
                .andExpect(MockMvcResultMatchers.status().isBadRequest()).andExpect(jsonPath("$.code").value("WORKING_HOURS_INVALID"));
    }

    @Test
    void weekdaysOnlyEightToFive() throws Exception {
        Login owner = manager();
        String json = create(owner, body("Hafta içi", week(5, "08:00", "17:00", false)));
        assertThat(JsonPath.<List<?>>read(json, "$.workingHours.days")).hasSize(7);
        assertThat(read(json, "$.workingHours.days[0].day")).isEqualTo("MONDAY");
        assertThat(read(json, "$.workingHours.days[0].open")).isEqualTo("true");
        assertThat(read(json, "$.workingHours.days[0].opensAt")).isEqualTo("08:00");
        assertThat(read(json, "$.workingHours.days[4].closesAt")).isEqualTo("17:00");
        assertThat(read(json, "$.workingHours.days[5].day")).isEqualTo("SATURDAY");
        assertThat(read(json, "$.workingHours.days[5].open")).isEqualTo("false");
        assertThat(JsonPath.<Object>read(json, "$.workingHours.days[5].opensAt")).isNull();
        assertThat(JsonPath.<Object>read(json, "$.workingHours.days[6].closesAt")).isNull();
        assertThat(read(json, "$.workingHours.publicHolidaysClosed")).isEqualTo("false");
        String id = read(json, "$.id");
        assertThat(jdbc.queryForObject("select count(*) from provider_working_day where provider_id = ?::uuid", Integer.class, id)).isEqualTo(7);
        assertThat(jdbc.queryForObject("select public_holidays_closed from provider where id = ?::uuid", Boolean.class, id)).isFalse();
    }

    @Test
    void customHoursPerDayAnyOrderAndMinutes() throws Exception {
        Login owner = manager();
        // Sent out of order, answered Monday to Sunday.
        String h = hours(true, open("SATURDAY", "08:00", "12:00"), open("MONDAY", "10:00", "16:00"), open("TUESDAY", "10:00", "16:00"),
                open("WEDNESDAY", "12:00", "18:30"), open("THURSDAY", "12:00", "18:30"), open("FRIDAY", "00:00", "23:59"), closed("SUNDAY"));
        String json = create(owner, body("Özel", h));
        assertThat(read(json, "$.workingHours.days[0].day")).isEqualTo("MONDAY");
        assertThat(read(json, "$.workingHours.days[1].closesAt")).isEqualTo("16:00");
        assertThat(read(json, "$.workingHours.days[2].closesAt")).isEqualTo("18:30");
        assertThat(read(json, "$.workingHours.days[4].opensAt")).isEqualTo("00:00");
        assertThat(read(json, "$.workingHours.days[4].closesAt")).isEqualTo("23:59");
        assertThat(read(json, "$.workingHours.days[5].opensAt")).isEqualTo("08:00");
        assertThat(read(json, "$.workingHours.days[6].open")).isEqualTo("false");
        assertThat(read(json, "$.workingHours.publicHolidaysClosed")).isEqualTo("true");
    }

    @Test
    void everyDayWithPublicHolidaysClosed() throws Exception {
        Login owner = manager();
        String json = create(owner, body("Her gün", week(7, "12:00", "18:00", true)));
        assertThat(read(json, "$.workingHours.days[6].day")).isEqualTo("SUNDAY");
        assertThat(read(json, "$.workingHours.days[6].open")).isEqualTo("true");
        assertThat(read(json, "$.workingHours.publicHolidaysClosed")).isEqualTo("true");
    }

    @Test
    void invalidShapesAreRefusedAndNothingIsCreated() throws Exception {
        Login m = manager();
        // 6 days
        expectInvalid(m, hours(true, open("MONDAY", "08:00", "17:00"), open("TUESDAY", "08:00", "17:00"), open("WEDNESDAY", "08:00", "17:00"),
                open("THURSDAY", "08:00", "17:00"), open("FRIDAY", "08:00", "17:00"), closed("SATURDAY")));
        // a day twice (7 entries, Sunday missing)
        expectInvalid(m, hours(true, open("MONDAY", "08:00", "17:00"), open("MONDAY", "09:00", "17:00"), closed("WEDNESDAY"), closed("THURSDAY"),
                closed("FRIDAY"), closed("SATURDAY"), closed("SUNDAY")));
        // no days at all, empty list, missing flag
        expectInvalid(m, "{\"publicHolidaysClosed\":true}");
        expectInvalid(m, "{\"days\":[],\"publicHolidaysClosed\":true}");
        String sevenClosed = week(0, "08:00", "17:00", true);
        expectInvalid(m, sevenClosed.replace(",\"publicHolidaysClosed\":true", ""));
        expectInvalid(m, sevenClosed.replace("\"publicHolidaysClosed\":true", "\"publicHolidaysClosed\":null"));
        // closes before opens, and at the same time
        expectInvalid(m, hours(true, open("MONDAY", "17:00", "08:00"), closed("TUESDAY"), closed("WEDNESDAY"), closed("THURSDAY"), closed("FRIDAY"),
                closed("SATURDAY"), closed("SUNDAY")));
        expectInvalid(m, hours(true, open("MONDAY", "08:00", "08:00"), closed("TUESDAY"), closed("WEDNESDAY"), closed("THURSDAY"), closed("FRIDAY"),
                closed("SATURDAY"), closed("SUNDAY")));
        String restDays = String.join(",", closed("TUESDAY"), closed("WEDNESDAY"), closed("THURSDAY"), closed("FRIDAY"), closed("SATURDAY"), closed("SUNDAY"));
        // open without times, with one time
        expectInvalid(m, "{\"days\":[{\"day\":\"MONDAY\",\"open\":true}," + restDays + "],\"publicHolidaysClosed\":true}");
        expectInvalid(m, "{\"days\":[{\"day\":\"MONDAY\",\"open\":true,\"opensAt\":\"08:00\"}," + restDays + "],\"publicHolidaysClosed\":true}");
        // open missing, day missing
        expectInvalid(m, "{\"days\":[{\"day\":\"MONDAY\"}," + restDays + "],\"publicHolidaysClosed\":true}");
        expectInvalid(m, "{\"days\":[{\"open\":false}," + restDays + "],\"publicHolidaysClosed\":true}");
        // closed with times
        expectInvalid(m, "{\"days\":[{\"day\":\"MONDAY\",\"open\":false,\"opensAt\":\"08:00\",\"closesAt\":\"17:00\"}," + restDays + "],\"publicHolidaysClosed\":true}");
        expectInvalid(m, "{\"days\":[{\"day\":\"MONDAY\",\"open\":false,\"opensAt\":\"08:00\"}," + restDays + "],\"publicHolidaysClosed\":true}");
        // bad time formats
        for (String bad : new String[] {"8:00", "24:00", "08:60", "08:00:00", "0800", "ab:cd", "", " 08:00"}) {
            expectInvalid(m, "{\"days\":[" + open("MONDAY", bad, "17:00") + "," + restDays + "],\"publicHolidaysClosed\":true}");
            expectInvalid(m, "{\"days\":[" + open("MONDAY", "01:00", bad) + "," + restDays + "],\"publicHolidaysClosed\":true}");
        }
        // an unknown day name cannot be read at all
        mvc.perform(authed(postJson("/api/v1/providers", body("X", "{\"days\":[" + open("FUNDAY", "08:00", "17:00") + "," + restDays
                + "],\"publicHolidaysClosed\":true}")), m.token()))
                .andExpect(MockMvcResultMatchers.status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        mvc.perform(authed(getReq("/api/v1/accounts/" + m.accountId() + "/provider"), m.token()))
                .andExpect(MockMvcResultMatchers.status().isNotFound()).andExpect(jsonPath("$.code").value("NO_PROVIDER"));
    }

    @Test
    void anUpdateReplacesClearsAndTracksTheHours() throws Exception {
        Login owner = manager();
        String json = create(owner, body("Takip", week(5, "08:00", "17:00", false)));
        String id = read(json, "$.id");
        String url = "/api/v1/providers/" + id;

        // The same hours again: the version moves, the log does not say working hours changed.
        mvc.perform(authed(putJson(url, withVersion(body("Takip", week(5, "08:00", "17:00", false)), 0)), owner.token()))
                .andExpect(MockMvcResultMatchers.status().isOk()).andExpect(jsonPath("$.version").value(1));
        assertThat(lastUpdateDetails(id)).doesNotContain("\"workingHours\"");

        // One day changes: tracked, the other days stay.
        String changed = hours(false, open("MONDAY", "09:00", "17:00"), open("TUESDAY", "08:00", "17:00"), open("WEDNESDAY", "08:00", "17:00"),
                open("THURSDAY", "08:00", "17:00"), open("FRIDAY", "08:00", "17:00"), closed("SATURDAY"), closed("SUNDAY"));
        mvc.perform(authed(putJson(url, withVersion(body("Takip", changed), 1)), owner.token()))
                .andExpect(MockMvcResultMatchers.status().isOk()).andExpect(jsonPath("$.workingHours.days[0].opensAt").value("09:00"))
                .andExpect(jsonPath("$.workingHours.days[1].opensAt").value("08:00"));
        assertThat(lastUpdateDetails(id)).contains("\"workingHours\"");

        // Only the holiday flag changes: tracked too. A closed day opens and an open day closes.
        String flipped = hours(true, open("MONDAY", "09:00", "17:00"), open("TUESDAY", "08:00", "17:00"), open("WEDNESDAY", "08:00", "17:00"),
                open("THURSDAY", "08:00", "17:00"), open("FRIDAY", "08:00", "17:00"), closed("SATURDAY"), closed("SUNDAY"));
        mvc.perform(authed(putJson(url, withVersion(body("Takip", flipped), 2)), owner.token()))
                .andExpect(MockMvcResultMatchers.status().isOk()).andExpect(jsonPath("$.workingHours.publicHolidaysClosed").value(true));
        assertThat(lastUpdateDetails(id)).contains("\"workingHours\"");
        String swapped = hours(true, closed("MONDAY"), open("TUESDAY", "08:00", "17:00"), open("WEDNESDAY", "08:00", "17:00"),
                open("THURSDAY", "08:00", "17:00"), open("FRIDAY", "08:00", "17:00"), closed("SATURDAY"), open("SUNDAY", "10:00", "14:00"));
        mvc.perform(authed(putJson(url, withVersion(body("Takip", swapped), 3)), owner.token()))
                .andExpect(MockMvcResultMatchers.status().isOk()).andExpect(jsonPath("$.workingHours.days[0].open").value(false))
                .andExpect(jsonPath("$.workingHours.days[0].opensAt").value(nullValue()))
                .andExpect(jsonPath("$.workingHours.days[6].opensAt").value("10:00"));

        // An invalid update changes nothing.
        mvc.perform(authed(putJson(url, withVersion(body("Takip", "{\"days\":[],\"publicHolidaysClosed\":true}"), 4)), owner.token()))
                .andExpect(MockMvcResultMatchers.status().isBadRequest()).andExpect(jsonPath("$.code").value("WORKING_HOURS_INVALID"));
        mvc.perform(authed(getReq(url), owner.token())).andExpect(jsonPath("$.version").value(4))
                .andExpect(jsonPath("$.workingHours.days[6].opensAt").value("10:00"));

        // Left out (or null) on a PUT keeps the stored hours and the flag, like monthlySummaryEmail: there is no clearing here.
        mvc.perform(authed(putJson(url, withVersion(body("Takip", null), 4)), owner.token()))
                .andExpect(MockMvcResultMatchers.status().isOk()).andExpect(jsonPath("$.version").value(5))
                .andExpect(jsonPath("$.workingHours.days.length()").value(7))
                .andExpect(jsonPath("$.workingHours.days[6].opensAt").value("10:00"))
                .andExpect(jsonPath("$.workingHours.publicHolidaysClosed").value(true));
        assertThat(lastUpdateDetails(id)).doesNotContain("\"workingHours\"");
        mvc.perform(authed(putJson(url, withVersion(body("Takip", "null"), 5)), owner.token()))
                .andExpect(MockMvcResultMatchers.status().isOk()).andExpect(jsonPath("$.workingHours.days.length()").value(7));
        assertThat(jdbc.queryForObject("select count(*) from provider_working_day where provider_id = ?::uuid", Integer.class, id)).isEqualTo(7);
        assertThat(jdbc.queryForObject("select public_holidays_closed from provider where id = ?::uuid", Boolean.class, id)).isTrue();

        // A new full set replaces the days.
        mvc.perform(authed(putJson(url, withVersion(body("Takip", week(7, "12:00", "18:00", false)), 6)), owner.token()))
                .andExpect(MockMvcResultMatchers.status().isOk()).andExpect(jsonPath("$.workingHours.days[6].opensAt").value("12:00"))
                .andExpect(jsonPath("$.workingHours.publicHolidaysClosed").value(false));
        assertThat(jdbc.queryForObject("select count(*) from provider_working_day where provider_id = ?::uuid", Integer.class, id)).isEqualTo(7);
    }

    private String lastUpdateDetails(String providerId) {
        return jdbc.queryForObject("select details::text from activity_log where provider_id = ?::uuid and action = 'PROVIDER_UPDATED' order by id desc limit 1",
                String.class, providerId);
    }

    @Test
    void theOldFreeTextStillWorksAsTheNoteAndNoHoursMeansNull() throws Exception {
        Login owner = manager();
        // What the live web app sends today: only the text.
        String old = note(providerBody("CLUB", "Eski"), "Hafta içi 09:00-21:00");
        String json = create(owner, old);
        String id = read(json, "$.id");
        assertThat(read(json, "$.workingHoursText")).isEqualTo("Hafta içi 09:00-21:00");
        assertThat(JsonPath.<Object>read(json, "$.workingHours")).isNull();

        // Hours and the note together; the note is the optional "Ek not".
        String both = note(body("Eski", week(5, "09:00", "21:00", false)), "Arife günleri 13:00'e kadar");
        mvc.perform(authed(putJson("/api/v1/providers/" + id, withVersion(both, 0)), owner.token()))
                .andExpect(MockMvcResultMatchers.status().isOk()).andExpect(jsonPath("$.workingHoursText").value("Arife günleri 13:00'e kadar"))
                .andExpect(jsonPath("$.workingHours.days.length()").value(7));
        // The note keeps its limit of 300.
        mvc.perform(authed(putJson("/api/v1/providers/" + id, withVersion(note(body("Eski", null), "a".repeat(301)), 1)),
                owner.token())).andExpect(MockMvcResultMatchers.status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        // The live web form: a full PUT with the text and without workingHours keeps the hours, and the text stays as sent.
        mvc.perform(authed(putJson("/api/v1/providers/" + id, withVersion(note(body("Eski", null), "Arife günleri 13:00'e kadar"), 1)), owner.token()))
                .andExpect(MockMvcResultMatchers.status().isOk()).andExpect(jsonPath("$.version").value(2))
                .andExpect(jsonPath("$.workingHoursText").value("Arife günleri 13:00'e kadar"))
                .andExpect(jsonPath("$.workingHours.days.length()").value(7))
                .andExpect(jsonPath("$.workingHours.days[0].opensAt").value("09:00"));
        // A text-only PUT on a provider without hours leaves them unset.
        Login other = manager();
        String plainId = read(create(other, providerBody("CLUB", "Düz2")), "$.id");
        mvc.perform(authed(putJson("/api/v1/providers/" + plainId, withVersion(note(body("Düz2", null), "Sadece metin"), 0)), other.token()))
                .andExpect(MockMvcResultMatchers.status().isOk()).andExpect(jsonPath("$.workingHours").value(nullValue()))
                .andExpect(jsonPath("$.workingHoursText").value("Sadece metin"));
    }

    @Test
    void thePublicPageShowsTheHoursAndTheNote() throws Exception {
        Login owner = manager();
        String json = create(owner, note(body("Herkese açık", week(7, "12:00", "18:00", true)), "Ek not"));
        String id = read(json, "$.id");
        String page = publicOk("/api/v1/providers/" + id + "/public");
        assertThat(read(page, "$.workingHoursText")).isEqualTo("Ek not");
        assertThat(JsonPath.<List<?>>read(page, "$.workingHours.days")).hasSize(7);
        assertThat(read(page, "$.workingHours.days[0].day")).isEqualTo("MONDAY");
        assertThat(read(page, "$.workingHours.days[6].day")).isEqualTo("SUNDAY");
        assertThat(read(page, "$.workingHours.days[3].opensAt")).isEqualTo("12:00");
        assertThat(read(page, "$.workingHours.days[3].closesAt")).isEqualTo("18:00");
        assertThat(read(page, "$.workingHours.publicHolidaysClosed")).isEqualTo("true");

        // A provider without hours: null (and the text only).
        Login other = manager();
        String plain = read(create(other, providerBody("CLUB", "Düz")), "$.id");
        String plainPage = publicOk("/api/v1/providers/" + plain + "/public");
        assertThat(JsonPath.<Object>read(plainPage, "$.workingHours")).isNull();
    }

    @Test
    void staffMayEditTheHours() throws Exception {
        Login owner = manager();
        String json = create(owner, body("Ekip", week(5, "08:00", "17:00", false)));
        String id = read(json, "$.id");
        Login staff = manager();
        addMember(id, staff.accountId(), "STAFF");
        mvc.perform(authed(putJson("/api/v1/providers/" + id, withVersion(body("Ekip", week(6, "10:00", "16:00", true)), 0)), staff.token()))
                .andExpect(MockMvcResultMatchers.status().isOk()).andExpect(jsonPath("$.workingHours.days[5].open").value(true))
                .andExpect(jsonPath("$.workingHours.days[5].opensAt").value("10:00"))
                .andExpect(jsonPath("$.workingHours.publicHolidaysClosed").value(true));
        // A manager of another provider cannot.
        Login stranger = manager();
        create(stranger, providerBody("CLUB", "Başkası"));
        mvc.perform(authed(putJson("/api/v1/providers/" + id, withVersion(body("Ekip", null), 1)), stranger.token()))
                .andExpect(MockMvcResultMatchers.status().isForbidden());
    }

    @Test
    void deletingTheProviderRemovesTheDays() throws Exception {
        Login owner = manager();
        String id = read(create(owner, body("Silinecek", week(7, "08:00", "09:00", false))), "$.id");
        mvc.perform(authed(deleteJson("/api/v1/providers/" + id, json("password", PASSWORD)), owner.token())).andExpect(MockMvcResultMatchers.status().isNoContent());
        assertThat(jdbc.queryForObject("select count(*) from provider_working_day where provider_id = ?::uuid", Integer.class, id)).isZero();
    }
}
