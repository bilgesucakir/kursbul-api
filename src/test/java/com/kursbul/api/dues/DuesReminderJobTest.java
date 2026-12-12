package com.kursbul.api.dues;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import com.kursbul.api.entity.account.enums.AccountLanguage;
import com.kursbul.api.entity.dues.enums.DuesReminderKind;
import com.kursbul.api.mail.DuesReminderEmail;
import com.kursbul.api.mail.EmailTemplates;
import com.kursbul.api.service.dues.DuesReminderRunService;
import com.kursbul.api.service.dues.DuesReminderRunService.Result;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * The daily payment reminders (doc 33 section 17). The service is called with a fixed Turkish day (the job class is not scheduled in tests), so the days
 * below are plain dates. The database is shared by all test classes: every test starts by switching every reminder off, then sets its own, and looks only
 * at the addresses and accounts it created.
 */
class DuesReminderJobTest extends DuesTestBase {

    // January 2027 is within 24 months of now (records may be made in advance), the enrolments start in 2026.
    private static final LocalDate JAN_1 = LocalDate.of(2027, 1, 1);
    private static final LocalDate JAN_3 = LocalDate.of(2027, 1, 3);
    private static final LocalDate JAN_5 = LocalDate.of(2027, 1, 5);

    @Autowired
    private DuesReminderRunService service;

    @BeforeEach
    void switchEveryReminderOff() {
        jdbc.update("update course set dues_reminder_start_day = null, dues_reminder_end_day = null where dues_reminder_start_day is not null");
    }

    @AfterEach
    void clearFailures() {
        mail.stopFailingDuesReminders();
    }

    // ---------------------------------------------------------------- fixtures

    private void remind(Org org, String course, int start, int end) throws Exception {
        ok(call(org.owner(), "PUT", url(org, course) + "/reminder", Map.of("startDay", start, "endDay", end)), 200);
    }

    /** An adult student of the course with a student email (inserted directly: the API keeps emails of adults only for 18+, which this is). */
    private String studentWithEmail(Org org, String course, String first, String email) throws Exception {
        String id = student(org.owner(), org, first, "Test");
        jdbc.update("update student set student_email = ? where id = ?::uuid", email, id);
        enrol(id, course, "2026-06-01", null);
        return id;
    }

    private static String address() {
        return "dues-" + java.util.UUID.randomUUID() + "@example.test";
    }

    private List<DuesReminderEmail> mails(String email) {
        return mail.duesReminders(email);
    }

    private int sentRows(String enrolmentOfStudent, String kind) {
        return jdbc.queryForObject("select count(*) from dues_reminder_sent where kind = ? and enrolment_id in (select id from course_enrolment where student_id = ?::uuid)",
                Integer.class, kind, enrolmentOfStudent);
    }

    private int inApp(Login account) {
        return jdbc.queryForObject("select count(*) from notification where account_id = ?::uuid and type = 'DUES_REMINDER'", Integer.class, account.accountId());
    }

    // ---------------------------------------------------------------- the days

    @Test
    void firstOnTheStartDayLastOnTheEndDayNothingOnOtherDaysAndASecondRunSendsNothingNew() throws Exception {
        Org org = org();
        String course = paid(org, "MONTHLY", "100");
        remind(org, course, 1, 5);
        String email = address();
        String student = studentWithEmail(org, course, "Ece", email);

        Result r = service.run(LocalDate.of(2027, 1, 2));
        assertThat(r.sent()).isZero();
        assertThat(service.run(JAN_3).sent()).isZero();
        assertThat(service.run(LocalDate.of(2027, 1, 4)).sent()).isZero();
        assertThat(mails(email)).isEmpty();

        r = service.run(JAN_1);
        assertThat(r.courses()).isEqualTo(1);
        assertThat(r.candidates()).isEqualTo(1);
        assertThat(r.sent()).isEqualTo(1);
        assertThat(mails(email)).hasSize(1);
        DuesReminderEmail first = mails(email).get(0);
        assertThat(first.kind()).isEqualTo(DuesReminderKind.FIRST);
        assertThat(first.accountId()).isNull();
        assertThat(first.language()).isEqualTo(AccountLanguage.TR);
        assertThat(first.startDay()).isEqualTo(1);
        assertThat(first.endDay()).isEqualTo(5);
        assertThat(sentRows(student, "FIRST")).isEqualTo(1);

        // The same day again (a rerun or a second instance): nothing new.
        r = service.run(JAN_1);
        assertThat(r.sent()).isZero();
        assertThat(r.skipped()).isEqualTo(1);
        assertThat(mails(email)).hasSize(1);

        r = service.run(JAN_5);
        assertThat(r.sent()).isEqualTo(1);
        assertThat(mails(email)).hasSize(2);
        assertThat(mails(email).get(1).kind()).isEqualTo(DuesReminderKind.LAST);
        assertThat(mails(email).get(1).dueDay()).isEqualTo(5);
        assertThat(service.run(JAN_5).sent()).isZero();
        assertThat(mails(email)).hasSize(2);
        assertThat(sentRows(student, "LAST")).isEqualTo(1);

        // The next month starts again.
        assertThat(service.run(LocalDate.of(2027, 2, 1)).sent()).isEqualTo(1);
        assertThat(mails(email)).hasSize(3);
    }

    @Test
    void theTextsSayWhyTheMailCameToSomeoneWithoutAnAccountAndNameNoStudent() throws Exception {
        Org org = org();
        String course = paid(org, "MONTHLY", "100");
        jdbc.update("update course set name = 'Yüzme Kursu' where id = ?::uuid", course);
        remind(org, course, 1, 5);
        String email = address();
        studentWithEmail(org, course, "Zeynep", email);
        service.run(JAN_1);
        service.run(JAN_5);

        String providerName = jdbc.queryForObject("select name from provider where id = ?::uuid", String.class, org.providerId());
        DuesReminderEmail first = mails(email).get(0);
        DuesReminderEmail last = mails(email).get(1);
        assertThat(EmailTemplates.duesReminderSubject(first)).isEqualTo("Aidat hatırlatması: Yüzme Kursu");
        String firstBody = EmailTemplates.duesReminderBody(first);
        assertThat(firstBody).contains("\"Yüzme Kursu\" için bu ayın aidatı her ayın 1. ile 5. günü arasında ödenir.")
                .contains(providerName + " kurumu öğrencinin aidat kayıtlarını Kursbul'da tuttuğu için gönderildi")
                .contains("kurumla iletişime geçin").doesNotContain("Zeynep").doesNotContain("Your ");
        String lastBody = EmailTemplates.duesReminderBody(last);
        assertThat(lastBody).contains("\"Yüzme Kursu\" için bu ayın aidatının son ödeme günü bugün (ayın 5. günü).").contains("kurumla iletişime geçin");
    }

    @Test
    void startEqualToEndSendsOnlyTheLastReminder() throws Exception {
        Org org = org();
        String course = paid(org, "MONTHLY", "100");
        remind(org, course, 5, 5);
        String email = address();
        String student = studentWithEmail(org, course, "Ece", email);
        service.run(LocalDate.of(2027, 1, 4));
        service.run(JAN_5);
        assertThat(mails(email)).hasSize(1);
        assertThat(mails(email).get(0).kind()).isEqualTo(DuesReminderKind.LAST);
        assertThat(sentRows(student, "FIRST")).isZero();
        assertThat(sentRows(student, "LAST")).isEqualTo(1);
    }

    @Test
    void aDayPastTheEndOfTheMonthMeansTheLastDayOfThatMonth() throws Exception {
        Org org = org();
        String course = paid(org, "MONTHLY", "100");
        remind(org, course, 1, 31);
        String email = address();
        studentWithEmail(org, course, "Ece", email);

        service.run(LocalDate.of(2027, 2, 1)); // FIRST
        service.run(LocalDate.of(2027, 2, 15)); // nothing
        service.run(LocalDate.of(2027, 2, 27)); // nothing
        assertThat(mails(email)).hasSize(1);
        service.run(LocalDate.of(2027, 2, 28)); // 31 in February: the 28th
        assertThat(mails(email)).hasSize(2);
        assertThat(mails(email).get(1).kind()).isEqualTo(DuesReminderKind.LAST);
        assertThat(mails(email).get(1).dueDay()).isEqualTo(28);
        assertThat(mails(email).get(1).endDay()).isEqualTo(31); // the days as the kurum set them
        // A leap year: the 29th.
        service.run(LocalDate.of(2028, 2, 29));
        assertThat(mails(email)).hasSize(3);
        assertThat(mails(email).get(2).dueDay()).isEqualTo(29);

        // 30 to 31 in February is one day: only the last reminder, on the 28th.
        Org org2 = org();
        String course2 = paid(org2, "MONTHLY", "100");
        remind(org2, course2, 30, 31);
        String email2 = address();
        studentWithEmail(org2, course2, "Mert", email2);
        service.run(LocalDate.of(2027, 2, 27));
        assertThat(mails(email2)).isEmpty();
        service.run(LocalDate.of(2027, 2, 28));
        assertThat(mails(email2)).hasSize(1);
        assertThat(mails(email2).get(0).kind()).isEqualTo(DuesReminderKind.LAST);
        // In a 31 day month the two days are different: 30th FIRST, 31st LAST.
        service.run(LocalDate.of(2027, 3, 30));
        service.run(LocalDate.of(2027, 3, 31));
        assertThat(mails(email2).stream().map(DuesReminderEmail::kind)).containsExactly(DuesReminderKind.LAST, DuesReminderKind.FIRST, DuesReminderKind.LAST);
    }

    // ---------------------------------------------------------------- who is reminded

    @Test
    void aStudentWhoPaidThisMonthIsSkippedAndACancelledRecordDoesNotCountAsPaid() throws Exception {
        Org org = org();
        String course = paid(org, "MONTHLY", "100");
        remind(org, course, 1, 5);
        String paidEmail = address();
        String cancelledEmail = address();
        String otherMonthEmail = address();
        String unpaidEmail = address();
        String paidStudent = studentWithEmail(org, course, "Ali", paidEmail);
        String cancelledStudent = studentWithEmail(org, course, "Can", cancelledEmail);
        String otherMonthStudent = studentWithEmail(org, course, "Deniz", otherMonthEmail);
        studentWithEmail(org, course, "Eda", unpaidEmail);

        record(org.owner(), org, course, rec(paidStudent, "2027-01-01", null));
        String id = read(record(org.owner(), org, course, rec(cancelledStudent, "2027-01-01", null)), "$.id");
        ok(call(org.owner(), "POST", url(org, course) + "/" + id + "/cancel", Map.of("version", 0, "reason", "yanlış")), 200);
        record(org.owner(), org, course, rec(otherMonthStudent, "2026-12-01", null)); // paid December, not January

        Result r = service.run(JAN_1);
        assertThat(r.candidates()).isEqualTo(3);
        assertThat(mails(paidEmail)).isEmpty();
        assertThat(mails(cancelledEmail)).hasSize(1);
        assertThat(mails(otherMonthEmail)).hasSize(1);
        assertThat(mails(unpaidEmail)).hasSize(1);

        // Paying between the two reminders: no second one.
        record(org.owner(), org, course, rec(unpaidStudentId(org, unpaidEmail), "2027-01-01", null));
        service.run(JAN_5);
        assertThat(mails(unpaidEmail)).hasSize(1);
        assertThat(mails(cancelledEmail)).hasSize(2);
    }

    private String unpaidStudentId(Org org, String email) {
        return jdbc.queryForObject("select id::text from student where student_email = ? and provider_id = ?::uuid", String.class, email, org.providerId());
    }

    @Test
    void onlyActiveStudentsWithAnOpenEnrolmentFromTheirFirstAidatPeriodOnAreReminded() throws Exception {
        Org org = org();
        String course = paid(org, "MONTHLY", "100");
        remind(org, course, 1, 5);
        String passiveEmail = address();
        String endedEmail = address();
        String notStartedEmail = address();
        String laterFirstPeriodEmail = address();
        String activeEmail = address();
        String passive = studentWithEmail(org, course, "Pasif", passiveEmail);
        jdbc.update("update student set status = 'PASSIVE' where id = ?::uuid", passive);
        String ended = student(org.owner(), org, "Bitti", "Test");
        jdbc.update("update student set student_email = ? where id = ?::uuid", endedEmail, ended);
        enrol(ended, course, "2026-06-01", "2026-12-31");
        String future = student(org.owner(), org, "Gelecek", "Test");
        jdbc.update("update student set student_email = ? where id = ?::uuid", notStartedEmail, future);
        enrol(future, course, "2027-01-10", null);
        String later = student(org.owner(), org, "Sonra", "Test");
        jdbc.update("update student set student_email = ? where id = ?::uuid", laterFirstPeriodEmail, later);
        enrol(later, course, "2026-06-01", null, "2027-02-01", null);
        studentWithEmail(org, course, "Aktif", activeEmail);

        service.run(JAN_1);
        assertThat(mails(passiveEmail)).isEmpty();
        assertThat(mails(endedEmail)).isEmpty();
        assertThat(mails(notStartedEmail)).isEmpty();
        assertThat(mails(laterFirstPeriodEmail)).isEmpty();
        assertThat(mails(activeEmail)).hasSize(1);
        // From their first aidat period on, the student is reminded.
        service.run(LocalDate.of(2027, 2, 1));
        assertThat(mails(laterFirstPeriodEmail)).hasSize(1);
    }

    @Test
    void courseThatAreNotMonthlyFreeArchivedOrOfAnInactiveProviderNeverSend() throws Exception {
        Org org = org();
        String monthly = paid(org, "MONTHLY", "100");
        String yearly = paid(org, "YEARLY", "1200");
        String free = course(org, "SPORTS", b -> {
            b.put("ageMin", 5);
            b.put("ageMax", 80);
        });
        String archived = paid(org, "MONTHLY", "100");
        // The API refuses the reminder on these, so the days are written directly (a bad row must still never send).
        for (String c : List.of(yearly, free)) {
            jdbc.update("update course set dues_reminder_start_day = 1, dues_reminder_end_day = 5 where id = ?::uuid", c);
        }
        remind(org, archived, 1, 5);
        jdbc.update("update course set status = 'ARCHIVED' where id = ?::uuid", archived);
        String sent = address();
        String yearlyEmail = address();
        String freeEmail = address();
        String archivedEmail = address();
        remind(org, monthly, 1, 5);
        studentWithEmail(org, monthly, "Ece", sent);
        studentWithEmail(org, yearly, "Mert", yearlyEmail);
        studentWithEmail(org, free, "Ada", freeEmail);
        studentWithEmail(org, archived, "Ali", archivedEmail);

        Result r = service.run(JAN_1);
        assertThat(r.courses()).isEqualTo(1);
        assertThat(mails(sent)).hasSize(1);
        assertThat(mails(yearlyEmail)).isEmpty();
        assertThat(mails(freeEmail)).isEmpty();
        assertThat(mails(archivedEmail)).isEmpty();

        // An inactive provider is not reminded either.
        jdbc.update("update provider set active = false where id = ?::uuid", org.providerId());
        service.run(JAN_5);
        assertThat(mails(sent)).hasSize(1);
    }

    // ---------------------------------------------------------------- who is reached

    @Test
    void aMinorIsReachedOnTheGuardianEmailAnAdultOnTheirOwnAndEachFallsBackToTheOther() throws Exception {
        Org org = org();
        String course = paid(org, "MONTHLY", "100");
        remind(org, course, 1, 5);
        String minorGuardian = address();
        String minorOwn = address();
        String minorOnlyOwn = address();
        String adultOwn = address();
        String adultGuardian = address();
        String adultOnlyGuardian = address();
        String nobody = student(org.owner(), org, "Kimse", "Test");
        enrol(nobody, course, "2026-06-01", null);

        String a = studentWithBoth(org, course, "Minora", minorOwn, minorGuardian, 12);
        String b = studentWithBoth(org, course, "Minorb", minorOwn + ".x", null, 12);
        jdbc.update("update student set student_email = ? where id = ?::uuid", minorOnlyOwn, b);
        String c = studentWithBoth(org, course, "Adulta", adultOwn, adultGuardian + ".unused", 30);
        String d = studentWithBoth(org, course, "Adultb", null, adultOnlyGuardian, 30);
        assertThat(List.of(a, b, c, d)).doesNotContainNull();

        Result r = service.run(JAN_1);
        assertThat(mails(minorGuardian)).hasSize(1);
        assertThat(mails(minorOwn)).isEmpty(); // the minor's own address is not used when a guardian address exists
        assertThat(mails(minorOnlyOwn)).hasSize(1); // no guardian address: the other one
        assertThat(mails(adultOwn)).hasSize(1);
        assertThat(mails(adultGuardian + ".unused")).isEmpty();
        assertThat(mails(adultOnlyGuardian)).hasSize(1);
        // No account and no email at all: skipped, nothing claimed, not an error.
        assertThat(r.failed()).isZero();
        assertThat(jdbc.queryForObject("select count(*) from dues_reminder_sent where enrolment_id in (select id from course_enrolment where student_id = ?::uuid)",
                Integer.class, nobody)).isZero();
        // The kurum adds an address later in the month: the last day reaches the student.
        String late = address();
        jdbc.update("update student set student_email = ? where id = ?::uuid", late, nobody);
        service.run(JAN_5);
        assertThat(mails(late)).hasSize(1);
        assertThat(mails(late).get(0).kind()).isEqualTo(DuesReminderKind.LAST);
    }

    private String studentWithBoth(Org org, String course, String first, String own, String guardian, int ageYears) throws Exception {
        String id = student(org.owner(), org, first, "Test");
        jdbc.update("update student set student_email = ?, guardian_email = ?, birth_date = ?::date where id = ?::uuid", own, guardian,
                LocalDate.of(2027, 1, 1).minusYears(ageYears).minusDays(40).toString(), id);
        enrol(id, course, "2026-06-01", null);
        return id;
    }

    @Test
    void aLinkedAccountGetsAnInAppNoticeAndAnEmailInItsLanguageAndRespectsTheSwitchedOffEmail() throws Exception {
        Org org = org();
        String course = paid(org, "MONTHLY", "100");
        jdbc.update("update course set name = 'Resim Atölyesi' where id = ?::uuid", course);
        remind(org, course, 1, 5);
        Login tr = plainUser();
        Login en = plainUser();
        Login quiet = plainUser();
        jdbc.update("update account set language = 'EN' where id = ?::uuid", en.accountId());
        jdbc.update("update account set language = 'TR' where id = ?::uuid", tr.accountId());
        String[] names = {"Cocuka", "Cocukb", "Cocukc"};
        int n = 0;
        for (Login parent : List.of(tr, en, quiet)) {
            String s = student(org.owner(), org, names[n++], "Test");
            jdbc.update("update student set linked_account_id = ?::uuid where id = ?::uuid", parent.accountId(), s);
            enrol(s, course, "2026-06-01", null);
        }
        // The account that switched the email of this type off.
        ok(call(quiet, "PUT", "/api/v1/accounts/" + quiet.accountId() + "/notification-preferences",
                Map.of("preferences", List.of(Map.of("type", "DUES_REMINDER", "channel", "EMAIL", "enabled", false)))), 200);

        Result r = service.run(JAN_1);
        assertThat(r.sent()).isEqualTo(3);
        // In-app for everyone; the email follows the switch and the language of the account.
        for (Login parent : List.of(tr, en, quiet)) {
            assertThat(inApp(parent)).as(parent.email()).isEqualTo(1);
        }
        assertThat(mails(tr.email())).hasSize(1);
        assertThat(mails(en.email())).hasSize(1);
        assertThat(mails(quiet.email())).isEmpty();
        DuesReminderEmail turkish = mails(tr.email()).get(0);
        DuesReminderEmail english = mails(en.email()).get(0);
        assertThat(turkish.accountId()).isEqualTo(java.util.UUID.fromString(tr.accountId()));
        assertThat(turkish.language()).isEqualTo(AccountLanguage.TR);
        assertThat(english.language()).isEqualTo(AccountLanguage.EN);
        assertThat(EmailTemplates.duesReminderSubject(turkish)).isEqualTo("Aidat hatırlatması: Resim Atölyesi");
        assertThat(EmailTemplates.duesReminderSubject(english)).isEqualTo("Dues reminder: Resim Atölyesi");
        assertThat(EmailTemplates.duesReminderBody(turkish)).contains("\"Resim Atölyesi\" için bu ayın aidatı her ayın 1. ile 5. günü arasında ödenir.")
                .contains("bildirim ayarlarınızdan").doesNotContain("gönderildi");
        assertThat(EmailTemplates.duesReminderBody(english)).contains("for \"Resim Atölyesi\" are payable between the 1st and the 5th of each month.")
                .contains("notification settings");

        // The data of the in-app row, as the inbox returns it.
        String inbox = ok(call(en, "GET", "/api/v1/accounts/" + en.accountId() + "/notifications", null), 200);
        List<Map<String, Object>> rows = JsonPath.read(inbox, "$.items[?(@.type=='DUES_REMINDER')]");
        assertThat(rows).hasSize(1);
        @SuppressWarnings("unchecked")
        Map<String, Object> payload = (Map<String, Object>) rows.get(0).get("payload");
        assertThat(payload).containsEntry("kind", "FIRST").containsEntry("courseId", course).containsEntry("courseName", "Resim Atölyesi")
                .containsEntry("providerId", org.providerId()).containsEntry("periodStart", "2027-01-01").containsEntry("startDay", 1)
                .containsEntry("endDay", 5).containsEntry("dueDay", 5).containsKey("providerName");

        // The last day: a second in-app row, a second email (not for the switched-off one).
        service.run(JAN_5);
        assertThat(inApp(en)).isEqualTo(2);
        assertThat(mails(en.email())).hasSize(2);
        assertThat(mails(quiet.email())).isEmpty();
        assertThat(inApp(quiet)).isEqualTo(2);
        assertThat(service.run(JAN_5).sent()).isZero();
        assertThat(inApp(en)).isEqualTo(2);

        // The defaults: the switch is on for both channels.
        String prefs = ok(call(tr, "GET", "/api/v1/accounts/" + tr.accountId() + "/notification-preferences", null), 200);
        assertThat(JsonPath.<List<Boolean>>read(prefs, "$.preferences[?(@.type=='DUES_REMINDER')].enabled")).containsExactly(true, true);
    }

    @Test
    void aStudentWhoPaidIsNotRemindedOnTheAccountEitherAndAFailingMailDoesNotStopTheOthers() throws Exception {
        Org org = org();
        String course = paid(org, "MONTHLY", "100");
        remind(org, course, 1, 5);
        String broken = address();
        String fine = address();
        studentWithEmail(org, course, "Ali", broken);
        studentWithEmail(org, course, "Ece", fine);
        Login paidParent = plainUser();
        String paidStudent = student(org.owner(), org, "Odedi", "Test");
        jdbc.update("update student set linked_account_id = ?::uuid where id = ?::uuid", paidParent.accountId(), paidStudent);
        enrol(paidStudent, course, "2026-06-01", null);
        record(org.owner(), org, course, rec(paidStudent, "2027-01-01", null));

        mail.failDuesRemindersTo(broken);
        Result r = service.run(JAN_1);
        assertThat(r.failed()).isZero(); // a mail that cannot be handed over is logged, it does not fail the run
        assertThat(mails(fine)).hasSize(1);
        assertThat(mails(broken)).isEmpty();
        assertThat(inApp(paidParent)).isZero();
        assertThat(mails(paidParent.email())).isEmpty();
    }

    @Test
    void anEnrolmentThatEndsAndAnAccountThatIsNotActiveAreNotReached() throws Exception {
        Org org = org();
        String course = paid(org, "MONTHLY", "100");
        remind(org, course, 1, 5);
        Login suspended = plainUser();
        String s = student(org.owner(), org, "Askida", "Test");
        jdbc.update("update student set linked_account_id = ?::uuid where id = ?::uuid", suspended.accountId(), s);
        enrol(s, course, "2026-06-01", null);
        jdbc.update("update account set status = 'DISABLED' where id = ?::uuid", suspended.accountId());
        Result r = service.run(JAN_1);
        assertThat(inApp(suspended)).isZero();
        assertThat(mails(suspended.email())).isEmpty();
        assertThat(r.failed()).isZero();
    }

    @Test
    void theEnrolmentCascadeRemovesTheSentRows() throws Exception {
        Org org = org();
        String course = paid(org, "MONTHLY", "100");
        remind(org, course, 1, 5);
        String email = address();
        String student = studentWithEmail(org, course, "Ece", email);
        service.run(JAN_1);
        assertThat(sentRows(student, "FIRST")).isEqualTo(1);
        jdbc.update("delete from student where id = ?::uuid", student);
        assertThat(jdbc.queryForObject("select count(*) from dues_reminder_sent s where not exists (select 1 from course_enrolment e where e.id = s.enrolment_id)",
                Integer.class)).isZero();
    }
}
