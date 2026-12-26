package com.kursbul.api.service.export.impl;

import com.kursbul.api.dto.export.ExportFile;
import com.kursbul.api.entity.application.ApplicationEntity;
import com.kursbul.api.entity.application.enums.ApplicationStatus;
import com.kursbul.api.entity.common.enums.Gender;
import com.kursbul.api.entity.course.CourseEntity;
import com.kursbul.api.entity.provider.ProviderEntity;
import com.kursbul.api.entity.reference.enums.CourseType;
import com.kursbul.api.exception.ApiException;
import com.kursbul.api.mapper.application.ApplicationMapper;
import com.kursbul.api.repository.application.ApplicationRepository;
import com.kursbul.api.repository.course.CourseRepository;
import com.kursbul.api.security.Caller;
import com.kursbul.api.service.activitylog.ActivityLogService;
import com.kursbul.api.service.export.ApplicantExportService;
import com.kursbul.api.service.export.support.ExportLimiter;
import com.kursbul.api.service.provider.support.ProviderAccess;
import com.kursbul.api.service.stats.support.StatsEntitlements;
import com.kursbul.api.service.stats.support.StatsEntitlements.StatsFeature;
import com.kursbul.api.util.StatsDays;
import com.kursbul.api.util.activitylog.ActivityActions;
import com.kursbul.api.util.dues.DuesRules;
import com.kursbul.api.util.export.ExportLabels;
import com.kursbul.api.util.export.ExportNames;
import com.kursbul.api.util.export.ExportSupport;
import com.kursbul.api.util.export.XlsxBook;
import com.kursbul.api.util.export.XlsxCalc;
import com.kursbul.api.util.export.XlsxCalc.When;
import com.kursbul.api.util.export.XlsxChart;
import com.kursbul.api.util.export.XlsxChart.Series;
import com.kursbul.api.util.export.XlsxFormula;
import com.kursbul.api.util.export.XlsxFormula.Ref;
import com.kursbul.api.util.export.XlsxSheet;
import com.kursbul.api.util.export.XlsxSheet.Phone;
import com.kursbul.api.util.export.XlsxStyles.Format;
import com.kursbul.api.util.export.XlsxSummary;
import com.kursbul.api.util.export.XlsxSummary.Card;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The applicant / student list of one course as an Excel file (doc 10 section 2, doc 24). The file holds personal data of
 * minors, so: the caller must have acknowledged the KVKK warning, health data is never exported (owner decision 2026-12-06), the course
 * is looked up together with the provider of the path (a foreign course is a 404), the export is counted against the rate
 * limit, and one activity log entry records that it happened (course id, row count, flags; never a value from the file).
 * No account id or account email is read: the rows come from the application only.
 */
@Service
public class ApplicantExportServiceImpl implements ApplicantExportService {

    private static final Set<ApplicationStatus> ALL = EnumSet.complementOf(EnumSet.of(ApplicationStatus.COURSE_DELETED));
    /** Where the next age range starts: 0-5, 6-8, 9-12, ... */
    private static final int[] AGE_RANGES = {6, 9, 13, 18, 25, 35, 45};

    private final CourseRepository courses;
    private final ApplicationRepository applications;
    private final ApplicationMapper mapper;
    private final ProviderAccess access;
    private final ActivityLogService activity;
    private final ExportLimiter limiter;
    private final StatsEntitlements entitlements;
    private final Clock clock;

    public ApplicantExportServiceImpl(CourseRepository courses, ApplicationRepository applications, ApplicationMapper mapper,
                                      ProviderAccess access, ActivityLogService activity,
                                      ExportLimiter limiter, StatsEntitlements entitlements, Clock clock) {
        this.courses = courses;
        this.applications = applications;
        this.mapper = mapper;
        this.access = access;
        this.activity = activity;
        this.limiter = limiter;
        this.entitlements = entitlements;
        this.clock = clock;
    }

    /**
     * @param statuses     which statuses to include; null or empty = every status
     * @param acknowledged the caller has seen the KVKK warning (the provider becomes the data controller of the file)
     */
    @Override
    @Transactional
    public ExportFile applicants(UUID providerId, UUID courseId, Set<ApplicationStatus> statuses, boolean acknowledged) {
        if (!acknowledged) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "KVKK_ACKNOWLEDGEMENT_REQUIRED",
                    "Confirm that you have read the KVKK warning (acknowledgeKvkk=true). The file contains personal data and you become its data controller.");
        }
        ProviderEntity provider = access.load(providerId);
        entitlements.requireStats(providerId, StatsFeature.EXPORTS);
        CourseEntity course = courses.findByIdAndProvider_Id(courseId, providerId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "COURSE_NOT_FOUND", "Course not found."));
        Set<ApplicationStatus> wanted = statuses == null || statuses.isEmpty() ? ALL : EnumSet.copyOf(statuses);
        limiter.check();

        List<ApplicationEntity> rows = applications.findByCourse_IdAndStatusInOrderBySubmittedAtAscIdAsc(courseId, wanted);

        boolean sports = course.getType() == CourseType.SPORTS;
        boolean education = course.getType() == CourseType.EDUCATION;
        LocalDate today = mapper.today();

        try (XlsxBook book = new XlsxBook()) {
            LocalDate first = rows.isEmpty() ? null : day(rows.getFirst().getSubmittedAt());
            LocalDate last = rows.isEmpty() ? null : day(rows.getLast().getSubmittedAt());
            XlsxSummary summary = book.summary(28, 18, 18, 18, 24, 4, 14, 14);
            summary.banner("Başvuru özeti: " + course.getName(), provider.getName() + (first == null ? "" : "  |  " + ExportSupport.range(first, last)));
            summary(book, summary, rows, List.copyOf(wanted), ExportSupport.months(first, last), sports, education, today);
            list(book.sheet("Başvurular"), rows, sports, education, today);
            book.info().row("Kurs", course.getName())
                    .row("Oluşturulma tarihi", today)
                    .row("Satır sayısı", rows.size())
                    .text("Sağlık bilgileri (boy, kilo, özel destek ihtiyacı) dışa aktarılmaz.")
                    .row("Durumlar", String.join(", ", wanted.stream().map(ExportLabels::status).toList()))
                    .finish();
            byte[] bytes = book.bytes();

            // Names, numbers and flags only: nothing of what is in the file (doc 11).
            Map<String, Object> details = new LinkedHashMap<>();
            details.put("rowCount", rows.size());
            details.put("statuses", wanted.stream().map(Enum::name).toList());
            activity.record(Caller.accountId(), access.actorRole(providerId), providerId, null, ActivityActions.EXPORT_APPLICANTS,
                    ActivityActions.TARGET_COURSE, courseId, details);
            return new ExportFile(bytes, ExportNames.applicants(course.getName(), today), ExportFile.XLSX);
        }
    }

    /** The list, the newest application first. */
    private static void list(XlsxSheet sheet, List<ApplicationEntity> rows, boolean sports, boolean education, LocalDate today) {
        List<String> head = new ArrayList<>(List.of("Ad Soyad", education ? "Yaş / Sınıf" : "Yaş"));
        if (sports) {
            head.add("Cinsiyet");
        }
        head.addAll(List.of("Başvuran", "Veli / vasi adı soyadı", "Veli / vasi telefonu", "Başvuranın telefonu", "Durum", "Başvuru tarihi", "Kabul tarihi",
                "Başvuru ayı", "Kabule kadar (gün)"));
        sheet.list(head.toArray(String[]::new));
        for (ApplicationEntity a : rows.reversed()) {
            int age = ApplicationMapper.ageOn(a.getApplicantBirthDate(), today);
            List<Object> cells = new ArrayList<>();
            cells.add(a.getApplicantFirstName() + " " + a.getApplicantLastName());
            cells.add(education && a.getApplicantGrade() != null ? ExportLabels.grade(a.getApplicantGrade()) : (Object) age);
            if (sports) {
                cells.add(ExportLabels.gender(a.getApplicantGender()));
            }
            cells.add(ExportLabels.relationship(a.getRelationship()));
            boolean guardian = age < 18 && a.getGuardianFirstName() != null;
            cells.add(guardian ? a.getGuardianFirstName() + " " + a.getGuardianLastName() : null);
            cells.add(guardian ? new Phone(a.getGuardianPhone()) : null);
            cells.add(a.getApplicantPhone() == null ? null : new Phone(a.getApplicantPhone()));
            cells.add(ExportLabels.status(a.getStatus()));
            cells.add(day(a.getSubmittedAt()));
            cells.add(day(a.getAcceptedAt()));
            cells.add(DuesRules.monthName(day(a.getSubmittedAt())));
            cells.add(a.getAcceptedAt() == null ? null : daysToAccept(a));
            sheet.row(cells.toArray());
        }
        sheet.wide(1, 1).finish();
    }

    private static long daysToAccept(ApplicationEntity a) {
        return ChronoUnit.DAYS.between(day(a.getSubmittedAt()), day(a.getAcceptedAt()));
    }

    /** An age or grade as a group of the summary: sorted by {@code order}. */
    private record Group(int order, String label) {
    }

    /** Few different ages: each its own group. Many: ranges, else the page would be a long list of ages. */
    private static Group group(ApplicationEntity a, boolean education, boolean ranges, LocalDate today) {
        if (education && a.getApplicantGrade() != null) {
            return new Group(a.getApplicantGrade(), ExportLabels.grade(a.getApplicantGrade()));
        }
        int age = ApplicationMapper.ageOn(a.getApplicantBirthDate(), today);
        if (!ranges) {
            return new Group(100 + age, age + " yaş");
        }
        int from = 0;
        for (int next : AGE_RANGES) {
            if (age < next) {
                return new Group(100 + from, from + "-" + (next - 1) + " yaş");
            }
            from = next;
        }
        return new Group(100 + from, from + " yaş ve üzeri");
    }

    private static void summary(XlsxBook book, XlsxSummary page, List<ApplicationEntity> rows, List<ApplicationStatus> statuses, List<LocalDate> months,
                                boolean sports, boolean education, LocalDate today) {
        boolean ranges = rows.stream().map(a -> group(a, education, false, today)).distinct().count() > 10;
        List<Group> groups = rows.stream().map(a -> group(a, education, ranges, today)).distinct().sorted(Comparator.comparingInt(Group::order)).toList();
        List<Gender> genders = List.of(Gender.FEMALE, Gender.MALE);

        XlsxCalc calc = book.calc(4, 3); // month, status, age group, gender -> applications, accepted (ever), days until accepted
        for (ApplicationEntity a : rows) {
            int[] key = {months.indexOf(day(a.getSubmittedAt()).withDayOfMonth(1)) + 1, statuses.indexOf(a.getStatus()) + 1,
                    groups.indexOf(group(a, education, ranges, today)) + 1, !sports ? 0 : a.getApplicantGender() == Gender.MALE ? 2 : 1};
            calc.add(0, 1, key);
            if (a.getAcceptedAt() != null) {
                calc.add(1, 1, key);
                calc.add(2, daysToAccept(a), key);
            }
        }
        calc.write();

        int box = page.next();
        When month = page.filter(calc, 0, "Ay seçin", "Tüm aylar", months.stream().map(DuesRules::monthName).toList());
        if (month != null) {
            page.filterHint(box, "Sarı kutudan seçin; bu sayfadaki sayılar ve grafik değişir.").skip(1);
        }
        int numbers = page.next() + 1;
        List<Integer> waiting = new ArrayList<>();
        for (ApplicationStatus s : List.of(ApplicationStatus.SUBMITTED, ApplicationStatus.IN_REVIEW, ApplicationStatus.TRYOUT_PENDING)) {
            if (statuses.contains(s)) {
                waiting.add(statuses.indexOf(s) + 1);
            }
        }
        // Accepted among the decided ones, as on the statistics page: open and withdrawn applications say nothing yet.
        XlsxFormula rejected = statuses.contains(ApplicationStatus.REJECTED) ? calc.sum(0, When.is(1, statuses.indexOf(ApplicationStatus.REJECTED) + 1), month) : null;
        page.cards(new Card("Başvuru", calc.sum(0, month), Format.INT),
                new Card("Kabul edildi", calc.sum(1, month), Format.INT),
                new Card("Kabul oranı", XlsxFormula.shareOfBoth(new Ref(numbers, 1), rejected), Format.PERCENT),
                new Card("Cevap bekleyen", calc.sumOver(0, 1, waiting, month), Format.INT),
                new Card("Kabule kadar ortalama gün", XlsxFormula.average(calc.sum(2, month), new Ref(numbers, 1)), Format.DECIMAL));
        page.note("Kabul oranı yalnızca sonuçlanan başvurulara bakar: kabul edilenler / (kabul edilenler + reddedilenler).").skip(1);
        if (rows.isEmpty()) {
            page.note("Bu kursta başvuru yok.");
            return;
        }
        int top = page.next();
        breakdown(page, calc, "Duruma göre", "Durum", statuses.stream().map(ExportLabels::status).toList(), 1, month);
        breakdown(page, calc, education ? "Yaşa ve sınıfa göre" : "Yaşa göre", education ? "Yaş / Sınıf" : "Yaş", groups.stream().map(Group::label).toList(), 2, month);
        if (sports) {
            breakdown(page, calc, "Cinsiyete göre", "Cinsiyet", genders.stream().map(ExportLabels::gender).toList(), 3, month);
        }
        page.chart(new XlsxChart("Duruma göre başvurular", true, false, false, top + 2, top + 1 + statuses.size(), List.of(new Series("Başvuru", 1, XlsxChart.BLUE)),
                        statuses.stream().mapToLong(s -> rows.stream().filter(a -> a.getStatus() == s).count()).max().orElse(0)),
                3, top, 8, Math.max(page.next() - 1, top + 15));
    }

    private static void breakdown(XlsxSummary page, XlsxCalc calc, String title, String first, List<String> names, int key, When month) {
        int top = page.tableTop();
        int last = top + names.size() - 1;
        List<Object[]> rows = new ArrayList<>();
        for (int i = 0; i < names.size(); i++) {
            rows.add(new Object[]{names.get(i), calc.sum(0, When.is(key, i + 1), month), XlsxFormula.shareOfSum(new Ref(top + i, 1), new Ref(top, 1), new Ref(last, 1))});
        }
        page.table(title, List.of(first, "Başvuru", "Pay"), List.of(Format.INT, Format.PERCENT), rows, null).bars(top, last, 2);
    }

    private static LocalDate day(Instant at) {
        return at == null ? null : at.atZone(StatsDays.ZONE).toLocalDate();
    }
}
