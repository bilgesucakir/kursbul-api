package com.kursbul.api.export;

import static org.assertj.core.api.Assertions.assertThat;

import com.kursbul.api.entity.account.enums.AccountLanguage;
import com.kursbul.api.mail.EmailTemplates;
import com.kursbul.api.mail.MonthlySummaryEmail;
import com.kursbul.api.service.export.MonthlySummaryService;
import com.kursbul.api.service.export.MonthlySummaryService.Result;
import com.kursbul.api.support.SearchTestBase;
import com.kursbul.api.util.StatsDays;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.openpdf.text.pdf.PdfReader;
import org.openpdf.text.pdf.parser.PdfTextExtractor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MvcResult;

/**
 * The monthly summary email (doc 24): who gets it, who does not, idempotency, failure isolation, the setting. The job class is
 * not scheduled in tests; the service is called directly. The database is shared by all test classes, so every test uses its own
 * month (a year no other test uses) and looks only at the addresses of its own accounts.
 */
class MonthlySummaryTest extends SearchTestBase {

    private static final AtomicInteger NEXT_MONTH = new AtomicInteger(1);

    @Autowired
    private MonthlySummaryService service;
    @Autowired
    private Clock clock;

    /** A month in 2020 that no other test uses. */
    private static YearMonth ownMonth() {
        return YearMonth.of(2020, NEXT_MONTH.getAndIncrement());
    }

    @AfterEach
    void clearFailures() {
        mail.stopFailingSummaries();
    }

    // ---------------------------------------------------------------- fixtures

    private record Prov(String id, Login owner, String contactEmail) {
    }

    /** A provider with a verified owner and, when asked, one published course. */
    private Prov provider(boolean publishedCourse) throws Exception {
        Login owner = manager();
        String contact = "contact-" + UUID.randomUUID() + "@example.test";
        MvcResult r = postAs(owner, "/api/v1/providers", "{\"providerType\":\"CLUB\",\"name\":\"Şişli Kulübü " + newTag()
                + "\",\"phone\":\"0532 123 45 67\",\"email\":\"" + contact + "\"}");
        assertThat(r.getResponse().getStatus()).as(r.getResponse().getContentAsString()).isEqualTo(201);
        String id = read(r.getResponse().getContentAsString(), "$.id");
        if (publishedCourse) {
            venue(owner, id, districtId(7, 0), centreLat(districtId(7, 0)), centreLng(districtId(7, 0)), true, true, null, "Test Sokak 1", "Hall");
            publish(owner, id, courseBody("SPORTS", "Yüzme " + newTag()));
        }
        return new Prov(id, owner, contact);
    }

    private String getProvider(Login who, String providerId) throws Exception {
        MvcResult r = mvc.perform(authed(getReq("/api/v1/providers/" + providerId), who.token())).andReturn();
        assertThat(r.getResponse().getStatus()).isEqualTo(200);
        return r.getResponse().getContentAsString();
    }

    private MvcResult update(Login who, Prov p, int version, String extra) throws Exception {
        String body = "{\"version\":" + version + ",\"providerType\":\"CLUB\",\"name\":\"Şişli Kulübü\",\"phone\":\"0532 123 45 67\"" + extra + "}";
        return mvc.perform(authed(putJson("/api/v1/providers/" + p.id(), body), who.token())).andReturn();
    }

    // ---------------------------------------------------------------- recipients

    @Test
    void sendsToActiveVerifiedOwnersOnly() throws Exception {
        Prov p = provider(true);
        Login owner2 = manager();
        addMember(p.id(), owner2.accountId(), "OWNER");
        Login staff = manager();
        addMember(p.id(), staff.accountId(), "STAFF");
        Login suspended = manager();
        addMember(p.id(), suspended.accountId(), "OWNER");
        jdbc.update("update account set status = 'DISABLED' where id = ?::uuid", suspended.accountId());
        Login unverified = manager();
        addMember(p.id(), unverified.accountId(), "OWNER");
        jdbc.update("update account set email_verified_at = null where id = ?::uuid", unverified.accountId());

        YearMonth month = ownMonth();
        Result result = service.run(month);

        assertThat(result.sent()).isGreaterThanOrEqualTo(1);
        assertThat(mail.summaries(p.owner().email(), month)).hasSize(1);
        assertThat(mail.summaries(owner2.email(), month)).hasSize(1);
        assertThat(mail.summaries(staff.email())).isEmpty();
        assertThat(mail.summaries(suspended.email())).isEmpty();
        assertThat(mail.summaries(unverified.email())).isEmpty();
        // The public contact email of the provider is never a recipient.
        assertThat(mail.summaries(p.contactEmail())).isEmpty();
        // One send per provider and month, and one activity entry written by the system.
        assertThat(jdbc.queryForObject("select count(*) from monthly_summary_sent where provider_id = ?::uuid and month = ?", Integer.class,
                p.id(), java.sql.Date.valueOf(month.atDay(1)))).isEqualTo(1);
    }

    @Test
    void everyOwnerGetsTheSummaryInTheLanguageOfTheirOwnAccount() throws Exception {
        Prov p = provider(true);
        Login english = manager();
        addMember(p.id(), english.accountId(), "OWNER");
        mvc.perform(authed(putJson("/api/v1/accounts/" + english.accountId() + "/profile", "{\"firstName\":\"Test\",\"lastName\":\"Person\",\"language\":\"EN\"}"),
                english.token())).andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk());

        YearMonth month = ownMonth();
        service.run(month);

        assertThat(mail.summaries(p.owner().email(), month)).singleElement().satisfies(e -> assertThat(e.language()).isEqualTo(com.kursbul.api.entity.account.enums.AccountLanguage.TR));
        assertThat(mail.summaries(english.email(), month)).singleElement().satisfies(e -> assertThat(e.language()).isEqualTo(com.kursbul.api.entity.account.enums.AccountLanguage.EN));
    }

    @Test
    void skipsProvidersWithTheSettingOffNoCoursesOnlyDraftsAndInactive() throws Exception {
        Prov control = provider(true);
        Prov off = provider(true);
        Prov none = provider(false);
        Prov draftOnly = provider(false);
        venue(draftOnly.owner(), draftOnly.id(), districtId(7, 0), centreLat(districtId(7, 0)), centreLng(districtId(7, 0)), true, true, null, "Test Sokak 1", "Hall");
        draft(draftOnly.owner(), draftOnly.id(), courseBody("SPORTS", "Taslak " + newTag()));
        Prov inactive = provider(true);
        jdbc.update("update provider set active = false where id = ?::uuid", inactive.id());
        Prov archived = provider(true);
        String archivedCourse = jdbc.queryForObject("select id::text from course where provider_id = ?::uuid", String.class, archived.id());
        courseAction(archived.owner(), archived.id(), archivedCourse, "archive", 200);

        int version = Integer.parseInt(read(getProvider(off.owner(), off.id()), "$.version"));
        MvcResult r = update(off.owner(), off, version, ",\"monthlySummaryEmail\":false");
        assertThat(r.getResponse().getStatus()).as(r.getResponse().getContentAsString()).isEqualTo(200);

        YearMonth month = ownMonth();
        service.run(month);

        assertThat(mail.summaries(control.owner().email(), month)).hasSize(1);
        assertThat(mail.summaries(archived.owner().email(), month)).as("an archived course counts").hasSize(1);
        assertThat(mail.summaries(off.owner().email())).isEmpty();
        assertThat(mail.summaries(none.owner().email())).isEmpty();
        assertThat(mail.summaries(draftOnly.owner().email())).isEmpty();
        assertThat(mail.summaries(inactive.owner().email())).isEmpty();
    }

    // ---------------------------------------------------------------- the attachment

    @Test
    void attachmentIsAValidPdfForThePreviousCalendarMonth() throws Exception {
        Prov p = provider(true);
        YearMonth previous = service.previousMonth();
        assertThat(previous).isEqualTo(YearMonth.from(StatsDays.today(clock)).minusMonths(1));

        service.runForPreviousMonth();

        List<MonthlySummaryEmail> sent = mail.summaries(p.owner().email(), previous);
        assertThat(sent).hasSize(1);
        MonthlySummaryEmail email = sent.get(0);
        assertThat(email.providerId()).hasToString(p.id());
        LocalDate from = previous.atDay(1);
        LocalDate to = previous.atEndOfMonth();
        assertThat(email.fileName()).isEqualTo("kursbul-ozet-rapor-" + from + "-" + to + ".pdf");
        assertThat(new String(email.pdf(), 0, 5, StandardCharsets.ISO_8859_1)).isEqualTo("%PDF-");

        String text = pdfText(email.pdf());
        assertThat(text).contains("Özet Rapor").contains(String.format("Dönem: %02d.%02d.%d - %02d.%02d.%d",
                from.getDayOfMonth(), from.getMonthValue(), from.getYear(), to.getDayOfMonth(), to.getMonthValue(), to.getYear()));
        assertThat(EmailTemplates.monthlySummarySubject(previous, AccountLanguage.TR)).startsWith("Kursbul aylık özetiniz: ")
                .endsWith(String.valueOf(previous.getYear()));
        assertThat(EmailTemplates.monthlySummaryBody(YearMonth.of(2026, 11), AccountLanguage.TR)).contains("Kursbul aylık özetiniz: Kasım 2026")
                .contains("Aylık özet e-postası");
    }

    private static String pdfText(byte[] pdf) throws Exception {
        PdfReader reader = new PdfReader(pdf);
        PdfTextExtractor extractor = new PdfTextExtractor(reader);
        StringBuilder text = new StringBuilder();
        for (int i = 1; i <= reader.getNumberOfPages(); i++) {
            text.append(extractor.getTextFromPage(i)).append('\n');
        }
        return text.toString();
    }

    // ---------------------------------------------------------------- idempotency and failures

    @Test
    void rerunDoesNotResendButTheNextMonthDoes() throws Exception {
        Prov p = provider(true);
        YearMonth month = ownMonth();

        service.run(month);
        Result again = service.run(month);

        assertThat(mail.summaries(p.owner().email(), month)).hasSize(1);
        assertThat(again.failed()).isZero();
        assertThat(jdbc.queryForObject("select count(*) from monthly_summary_sent where provider_id = ?::uuid", Integer.class, p.id())).isEqualTo(1);

        YearMonth next = ownMonth();
        service.run(next);
        assertThat(mail.summaries(p.owner().email(), next)).hasSize(1);
        assertThat(jdbc.queryForObject("select count(*) from monthly_summary_sent where provider_id = ?::uuid", Integer.class, p.id())).isEqualTo(2);
    }

    @Test
    void oneFailingProviderDoesNotBlockTheOthersAndIsRetriedOnTheNextRun() throws Exception {
        Prov bad = provider(true);
        Prov good = provider(true);
        mail.failSummariesTo(bad.owner().email());
        YearMonth month = ownMonth();

        Result result = service.run(month);

        assertThat(result.failed()).isGreaterThanOrEqualTo(1);
        assertThat(mail.summaries(good.owner().email(), month)).hasSize(1);
        assertThat(mail.summaries(bad.owner().email())).isEmpty();
        // Nothing was recorded for the failed provider, so no summary is lost.
        assertThat(jdbc.queryForObject("select count(*) from monthly_summary_sent where provider_id = ?::uuid", Integer.class, bad.id())).isZero();
        assertThat(jdbc.queryForObject("select count(*) from activity_log where provider_id = ?::uuid and action = 'MONTHLY_SUMMARY_SENT'", Integer.class, bad.id())).isZero();

        mail.stopFailingSummaries();
        service.run(month);
        assertThat(mail.summaries(bad.owner().email(), month)).hasSize(1);
        assertThat(mail.summaries(good.owner().email(), month)).as("the good provider is not mailed twice").hasSize(1);
    }

    // ---------------------------------------------------------------- the setting

    @Test
    void settingIsOnByDefaultVisibleAndEditableByTheOwnerOnly() throws Exception {
        Prov p = provider(false);
        Login staff = manager();
        addMember(p.id(), staff.accountId(), "STAFF");

        String created = getProvider(p.owner(), p.id());
        assertThat(read(created, "$.monthlySummaryEmail")).isEqualTo("true");
        int version = Integer.parseInt(read(created, "$.version"));

        // Staff may read it but not change it.
        assertThat(read(getProvider(staff, p.id()), "$.monthlySummaryEmail")).isEqualTo("true");
        MvcResult denied = update(staff, p, version, ",\"monthlySummaryEmail\":false");
        assertThat(denied.getResponse().getStatus()).isEqualTo(403);
        assertThat(read(denied.getResponse().getContentAsString(), "$.code")).isEqualTo("OWNER_ONLY");

        MvcResult off = update(p.owner(), p, version, ",\"monthlySummaryEmail\":false");
        assertThat(off.getResponse().getStatus()).as(off.getResponse().getContentAsString()).isEqualTo(200);
        assertThat(read(off.getResponse().getContentAsString(), "$.monthlySummaryEmail")).isEqualTo("false");
        assertThat(read(getProvider(p.owner(), p.id()), "$.monthlySummaryEmail")).isEqualTo("false");
        assertThat(jdbc.queryForObject("select monthly_summary_email from provider where id = ?::uuid", Boolean.class, p.id())).isFalse();

        // Leaving the field out keeps the value.
        int v2 = Integer.parseInt(read(off.getResponse().getContentAsString(), "$.version"));
        MvcResult kept = update(p.owner(), p, v2, "");
        assertThat(kept.getResponse().getStatus()).isEqualTo(200);
        assertThat(read(kept.getResponse().getContentAsString(), "$.monthlySummaryEmail")).isEqualTo("false");

        // The change is in the activity log as a field name only.
        String details = jdbc.queryForObject("select details::text from activity_log where provider_id = ?::uuid and action = 'PROVIDER_UPDATED' "
                + "order by id limit 1", String.class, p.id());
        assertThat(details).contains("monthlySummaryEmail");

        MvcResult on = update(p.owner(), p, Integer.parseInt(read(kept.getResponse().getContentAsString(), "$.version")), ",\"monthlySummaryEmail\":true");
        assertThat(read(on.getResponse().getContentAsString(), "$.monthlySummaryEmail")).isEqualTo("true");
    }

    @Test
    void providerCanOptOutAtCreation() throws Exception {
        Login owner = manager();
        MvcResult r = postAs(owner, "/api/v1/providers", "{\"providerType\":\"CLUB\",\"name\":\"X " + newTag()
                + "\",\"phone\":\"0532 123 45 67\",\"monthlySummaryEmail\":false}");
        assertThat(r.getResponse().getStatus()).isEqualTo(201);
        assertThat(read(r.getResponse().getContentAsString(), "$.monthlySummaryEmail")).isEqualTo("false");
    }

    // ---------------------------------------------------------------- privacy

    @Test
    void neitherTheEmailNorThePdfNorTheLogHoldsAnApplicantName() throws Exception {
        Prov p = provider(true);
        String course = jdbc.queryForObject("select id::text from course where provider_id = ?::uuid", String.class, p.id());
        Login applicant = plainUser();
        String first = "Zeynelabidin";
        String last = "Karaçalışkanoğlu";
        String guardian = "Gülbahar Yıldırımtürk";
        jdbc.update("insert into application (id, course_id, course_name_snapshot, provider_name_snapshot, account_id, status, applicant_first_name, "
                        + "applicant_last_name, applicant_birth_date, applicant_gender, applicant_grade, applicant_phone, relationship, guardian_first_name, "
                        + "guardian_last_name, guardian_phone, guardian_relationship, accepted_at, submitted_at) "
                        + "values (?, ?::uuid, 'c', 'p', ?::uuid, 'SUBMITTED', ?, ?, ?, 'FEMALE', null, null, 'CHILD', 'Gülbahar', 'Yıldırımtürk', '+905551112233', 'MOTHER', null, now())",
                UUID.randomUUID(), course, applicant.accountId(), first, last, LocalDate.now().minusYears(10));

        YearMonth month = ownMonth();
        service.run(month);

        MonthlySummaryEmail email = mail.summaries(p.owner().email(), month).get(0);
        String subject = EmailTemplates.monthlySummarySubject(month, null);
        String body = EmailTemplates.monthlySummaryBody(month, null);
        String pdf = pdfText(email.pdf());
        for (String forbidden : List.of(first, last, guardian, "Gülbahar", "+905551112233", applicant.email(), p.owner().email(), p.contactEmail())) {
            assertThat(subject).doesNotContain(forbidden);
            assertThat(body).doesNotContain(forbidden);
            assertThat(pdf).doesNotContain(forbidden);
        }
        assertThat(email.toString()).doesNotContain(p.owner().email()).doesNotContain("%PDF");
        String logged = jdbc.queryForObject("select coalesce(details::text, '') || target_type || actor_role from activity_log "
                + "where provider_id = ?::uuid and action = 'MONTHLY_SUMMARY_SENT'", String.class, p.id());
        assertThat(logged).contains(month.toString()).contains("SYSTEM").doesNotContain("@").doesNotContain(first);
    }
}
