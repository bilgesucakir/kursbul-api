package com.kursbul.api.service.attendance.impl;

import static com.kursbul.api.util.attendance.AttendanceRules.exportRange;

import com.kursbul.api.dto.export.ExportFile;
import com.kursbul.api.entity.attendance.AttendanceEntryEntity;
import com.kursbul.api.entity.attendance.AttendanceSessionEntity;
import com.kursbul.api.entity.course.CourseEntity;
import com.kursbul.api.entity.provider.ProviderEntity;
import com.kursbul.api.entity.student.StudentEntity;
import com.kursbul.api.exception.ApiException;
import com.kursbul.api.repository.attendance.AttendanceEntryRepository;
import com.kursbul.api.repository.attendance.AttendanceSessionRepository;
import com.kursbul.api.repository.course.CourseRepository;
import com.kursbul.api.security.Caller;
import com.kursbul.api.service.activitylog.ActivityLogService;
import com.kursbul.api.service.attendance.AttendanceExportService;
import com.kursbul.api.service.export.support.ExportLimiter;
import com.kursbul.api.service.provider.support.ProviderAccess;
import com.kursbul.api.service.stats.support.StatsEntitlements;
import com.kursbul.api.service.stats.support.StatsEntitlements.StatsFeature;
import com.kursbul.api.util.Text;
import com.kursbul.api.util.activitylog.ActivityActions;
import com.kursbul.api.util.attendance.AttendanceRules;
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
import com.kursbul.api.util.export.XlsxSheet.Styled;
import com.kursbul.api.util.export.XlsxStyles.Format;
import com.kursbul.api.util.export.XlsxStyles.Look;
import com.kursbul.api.util.export.XlsxSummary;
import com.kursbul.api.util.export.XlsxSummary.Card;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The yoklama Excel for a date range (doc 32, doc 24 sections 4a and 10): the page "Özet" with filters and charts, "Öğrenciler" (the rate of every
 * student), "Çizelge" (a grid to print) and the list "Yoklama", one row per student per yoklama, sorted by date-time and then name.
 * Texts go through {@link XlsxSheet} (string cells, formula-injection guard); dates and times are on the Turkish clock.
 */
@Service
public class AttendanceExportServiceImpl implements AttendanceExportService {

    /** The most rows a file may have (the workbook is built in memory). */
    static final int MAX_ROWS = 50_000;
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm:ss");
    private static final DateTimeFormatter DAY_MONTH = DateTimeFormatter.ofPattern("dd.MM");
    /** Below this rate a student is marked red. */
    private static final double LOW_RATE = 0.7;
    private static final int GRID_COLUMNS_PER_PAGE = 35;

    private final CourseRepository courses;
    private final AttendanceSessionRepository sessions;
    private final AttendanceEntryRepository entries;
    private final ProviderAccess access;
    private final ActivityLogService activity;
    private final ExportLimiter limiter;
    private final StatsEntitlements entitlements;
    private final Clock clock;

    public AttendanceExportServiceImpl(CourseRepository courses, AttendanceSessionRepository sessions, AttendanceEntryRepository entries,
                                       ProviderAccess access, ActivityLogService activity, ExportLimiter limiter, StatsEntitlements entitlements,
                                       Clock clock) {
        this.courses = courses;
        this.sessions = sessions;
        this.entries = entries;
        this.access = access;
        this.activity = activity;
        this.limiter = limiter;
        this.entitlements = entitlements;
        this.clock = clock;
    }

    @Override
    @Transactional
    public ExportFile export(UUID providerId, UUID courseId, LocalDate from, LocalDate to, boolean acknowledged) {
        return build(providerId, Objects.requireNonNull(courseId), false, from, to, acknowledged);
    }

    @Override
    @Transactional
    public ExportFile exportOfProvider(UUID providerId, UUID courseId, LocalDate from, LocalDate to, boolean acknowledged) {
        return build(providerId, courseId, true, from, to, acknowledged);
    }

    /**
     * One builder for both routes. {@code withCourseColumn} (the provider-wide file) adds the {@code Kurs} column; the file of one course keeps its
     * five columns. A null {@code courseId} (provider-wide only) means every course of the provider.
     */
    private ExportFile build(UUID providerId, UUID courseId, boolean withCourseColumn, LocalDate from, LocalDate to, boolean acknowledged) {
        if (!acknowledged) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "KVKK_ACKNOWLEDGEMENT_REQUIRED",
                    "Confirm that you have read the KVKK warning (acknowledgeKvkk=true). The file contains personal data and you become its data controller.");
        }
        if (from == null) {
            throw exportRange("The first date (from) is required.");
        }
        LocalDate last = to == null ? from : to;
        if (last.isBefore(from)) {
            throw exportRange("The start date is after the end date.");
        }
        if (from.isBefore(AttendanceRules.EARLIEST_DAY) || ChronoUnit.DAYS.between(from, last) + 1 > AttendanceRules.MAX_EXPORT_DAYS) {
            throw exportRange("The range is at most " + AttendanceRules.MAX_EXPORT_DAYS + " days, from 2000 on.");
        }
        ProviderEntity provider = access.load(providerId);
        entitlements.requireStats(providerId, StatsFeature.EXPORTS);
        CourseEntity course = courseId == null ? null : courses.findByIdAndProvider_Id(courseId, providerId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "COURSE_NOT_FOUND", "Course not found."));
        limiter.check();

        Instant start = AttendanceRules.startOfDay(from);
        Instant end = AttendanceRules.startOfDay(last.plusDays(1));
        long count = course == null ? entries.countInRangeOfProvider(providerId, start, end) : entries.countInRange(courseId, start, end);
        if (count > MAX_ROWS) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "EXPORT_TOO_LARGE", "Too many rows for one file. Choose a shorter range.");
        }
        List<AttendanceSessionEntity> found = course == null ? sessions.findInRangeOfProvider(providerId, start, end) : sessions.findInRange(courseId, start, end);
        if (course == null) { // oldest first, then by course name, so the file is in a stable order
            found = found.stream().sorted(Comparator.comparing(AttendanceSessionEntity::getHeldAt)
                    .thenComparing(s -> Text.fold(s.getCourse().getName())).thenComparing(AttendanceSessionEntity::getId)).toList();
        }
        Map<UUID, List<AttendanceEntryEntity>> bySession = new LinkedHashMap<>();
        if (!found.isEmpty()) {
            for (AttendanceEntryEntity e : entries.findOfSessions(found.stream().map(AttendanceSessionEntity::getId).toList())) {
                bySession.computeIfAbsent(e.getSession().getId(), k -> new ArrayList<>()).add(e);
            }
        }

        LocalDate today = AttendanceRules.dayOf(clock.instant());
        int rowCount = bySession.values().stream().mapToInt(List::size).sum();
        try (XlsxBook book = new XlsxBook()) {
            String range = ExportSupport.range(from, last);
            workbook(book, provider.getName() + "  |  " + (course == null ? "Tüm kurslar" : course.getName()) + "  |  " + range, withCourseColumn, found, bySession);
            book.info().row("Kurs", course == null ? "Tüm kurslar" : course.getName())
                    .row("Başlangıç tarihi", from)
                    .row("Bitiş tarihi", last)
                    .row("Oluşturulma tarihi", today)
                    .row("Yoklama sayısı", found.size())
                    .row("Satır sayısı", rowCount)
                    .text("Saatler Türkiye saatidir (Europe/Istanbul).")
                    .finish();
            byte[] bytes = book.bytes();

            // Dates and counts only: nothing of what is in the file (doc 11).
            Map<String, Object> details = new LinkedHashMap<>();
            details.put("from", from.toString());
            details.put("to", last.toString());
            details.put("sessions", found.size());
            details.put("rowCount", rowCount);
            activity.record(Caller.accountId(), access.actorRole(providerId), providerId, null, ActivityActions.EXPORT_ATTENDANCE,
                    course == null ? ActivityActions.TARGET_PROVIDER : ActivityActions.TARGET_COURSE, course == null ? providerId : courseId, details);
            return new ExportFile(bytes, ExportNames.attendance(course == null ? null : course.getName(), today), ExportFile.XLSX);
        }
    }

    /** One student in one course: how often there, how often not, the last lesson attended and the missed ones since. */
    private static final class Line {
        private final StudentEntity student;
        private final Map<UUID, Boolean> marks = new HashMap<>(); // session id -> was there
        private int present;
        private int absent;
        private int missedInARow;
        private LocalDate lastPresent;

        private Line(StudentEntity student) {
            this.student = student;
        }

        private void add(UUID session, LocalDate day, boolean here) {
            marks.put(session, here);
            if (here) {
                present++;
                missedInARow = 0;
                lastPresent = day;
            } else {
                absent++;
                missedInARow++;
            }
        }

        private double rate() {
            return present / (double) (present + absent);
        }
    }

    private static LocalDate dayOf(AttendanceSessionEntity s) {
        return AttendanceRules.dayOf(s.getHeldAt());
    }

    private void workbook(XlsxBook book, String subtitle, boolean withCourseColumn, List<AttendanceSessionEntity> found,
                          Map<UUID, List<AttendanceEntryEntity>> bySession) {
        // The courses by name, each with its sessions (oldest first) and its students.
        Map<UUID, List<AttendanceSessionEntity>> byCourse = new LinkedHashMap<>();
        found.stream().sorted(Comparator.comparing((AttendanceSessionEntity s) -> Text.fold(s.getCourse().getName())).thenComparing(s -> s.getCourse().getId())
                .thenComparing(AttendanceSessionEntity::getHeldAt)).forEach(s -> byCourse.computeIfAbsent(s.getCourse().getId(), k -> new ArrayList<>()).add(s));
        List<List<AttendanceSessionEntity>> courseSessions = new ArrayList<>(byCourse.values());
        List<String> courseNames = XlsxCalc.labels("Tüm kurslar", courseSessions.stream().map(l -> l.getFirst().getCourse().getName()).toList());
        List<LocalDate> months = found.isEmpty() ? List.of() : ExportSupport.months(dayOf(found.getFirst()), dayOf(found.getLast()));

        XlsxSummary summary = book.summary(30, 28, 14, 14, 16, 4, 16, 16, 16);
        XlsxCalc calc = book.calc(2, 4); // course, month -> lessons, there, not there, students with a low rate
        List<List<Line>> lines = new ArrayList<>();
        for (int c = 0; c < courseSessions.size(); c++) {
            Map<UUID, Line> students = new LinkedHashMap<>();
            for (AttendanceSessionEntity s : courseSessions.get(c)) {
                LocalDate day = dayOf(s);
                int month = months.indexOf(day.withDayOfMonth(1)) + 1;
                calc.add(0, 1, c + 1, month);
                for (AttendanceEntryEntity e : bySession.getOrDefault(s.getId(), List.of())) {
                    calc.add(e.isPresent() ? 1 : 2, 1, c + 1, month);
                    students.computeIfAbsent(e.getStudent().getId(), k -> new Line(e.getStudent())).add(s.getId(), day, e.isPresent());
                }
            }
            List<Line> sorted = students.values().stream().sorted(Comparator.comparing((Line l) -> l.student, AttendanceRules.BY_NAME)).toList();
            for (Line l : sorted) {
                if (l.rate() < LOW_RATE) {
                    calc.add(3, 1, c + 1, 0); // over all months: month 0 is in no month's sum
                }
            }
            lines.add(sorted);
        }
        calc.write();
        summary(summary.banner("Yoklama özeti", subtitle), calc, courseNames, months, bySession.values().stream().mapToLong(List::size).sum());
        students(book.sheet("Öğrenciler"), courseNames, lines);
        grid(book.sheet("Çizelge"), courseNames, courseSessions, lines);
        list(book.sheet("Yoklama"), withCourseColumn, found, bySession);
    }

    private static void summary(XlsxSummary page, XlsxCalc calc, List<String> courseNames, List<LocalDate> months, long marks) {
        int top = page.next();
        When course = page.filter(calc, 0, "Kurs seçin", "Tüm kurslar", courseNames);
        When month = page.filter(calc, 1, "Ay seçin", "Tüm aylar", months.stream().map(DuesRules::monthName).toList());
        if (page.next() > top) {
            page.filterHint(top, "Sarı kutudan seçin; bu sayfadaki sayılar ve grafikler değişir.").skip(1);
        }
        int numbers = page.next() + 1;
        page.cards(new Card("Yapılan ders", calc.sum(0, course, month), Format.INT),
                new Card("Katılım oranı", XlsxFormula.share(new Ref(numbers, 2), new Ref(numbers, 2), new Ref(numbers, 3)), Format.PERCENT),
                new Card("Geldi", calc.sum(1, course, month), Format.INT),
                new Card("Gelmedi", calc.sum(2, course, month), Format.INT),
                new Card("%70 altı öğrenci", calc.sum(3, course), Format.INT));
        if (courseNames.isEmpty()) {
            page.note("Bu tarih aralığında yoklama yok.");
            return;
        }
        int courseTop = breakdown(page, calc, "Kurslara göre", "Kurs", courseNames, 0, month);
        int monthTop = breakdown(page, calc, "Aylara göre", "Ay", months.stream().map(DuesRules::monthName).toList(), 1, course);
        page.note("%70 altı öğrenci bütün aylara bakar. Kimler olduğu Öğrenciler sayfasında kırmızı.").skip(1);
        int at = page.next();
        int shown = Math.min(courseNames.size(), XlsxSummary.CHART_ROWS);
        page.chart(new XlsxChart("Kurslara göre katılım oranı", true, false, true, courseTop, courseTop + shown - 1,
                List.of(new Series("Katılım oranı", 4, XlsxChart.BLUE)), 0), 0, at, 2, at + 15);
        page.chart(new XlsxChart("Aylara göre katılım", false, true, false, monthTop, monthTop + months.size() - 1,
                List.of(new Series("Geldi", 2, XlsxChart.BLUE), new Series("Gelmedi", 3, XlsxChart.PINK)), marks), 2, at, 9, at + 15);
    }

    /** Lessons, there, not there and the rate per course or per month; {@code other} is what the other filter box says. */
    private static int breakdown(XlsxSummary page, XlsxCalc calc, String title, String first, List<String> names, int key, When other) {
        int top = page.tableTop();
        List<Object[]> rows = new ArrayList<>();
        for (int i = 0; i < names.size(); i++) {
            When mine = When.is(key, i + 1);
            Ref here = new Ref(top + i, 2);
            rows.add(new Object[]{names.get(i), calc.sum(0, mine, other), calc.sum(1, mine, other), calc.sum(2, mine, other),
                    XlsxFormula.share(here, here, new Ref(top + i, 3))});
        }
        page.table(title, List.of(first, "Yapılan ders", "Geldi", "Gelmedi", "Katılım oranı"), List.of(Format.INT, Format.INT, Format.INT, Format.PERCENT), rows, null);
        page.bars(top, top + names.size() - 1, 4);
        return top;
    }

    private static void students(XlsxSheet sheet, List<String> courseNames, List<List<Line>> lines) {
        sheet.list("Öğrenci", "Kurs", "Geldi", "Gelmedi", "Katılım oranı", "Son geldiği ders", "Üst üste gelmediği son ders");
        for (int c = 0; c < lines.size(); c++) {
            for (Line l : lines.get(c)) {
                sheet.row(AttendanceRules.fullName(l.student), courseNames.get(c), l.present, l.absent,
                        Styled.of(l.rate(), Format.PERCENT).redIf(l.rate() < LOW_RATE), l.lastPresent,
                        Styled.of(l.missedInARow, Format.INT).redIf(l.missedInARow >= 2));
            }
        }
        sheet.finish();
    }

    /** One block per course: a row per student, a column per lesson. */
    private static void grid(XlsxSheet sheet, List<String> courseNames, List<List<AttendanceSessionEntity>> courseSessions, List<List<Line>> lines) {
        int most = courseSessions.stream().mapToInt(List::size).max().orElse(0);
        sheet.banner("Yoklama çizelgesi", "✓ geldi, – gelmedi, boş: o derste listede yoktu. Yazdırıp kullanabilirsiniz.", Math.max(most + 1, 12));
        for (int c = 0; c < courseSessions.size(); c++) {
            List<AttendanceSessionEntity> held = courseSessions.get(c);
            List<String> head = new ArrayList<>(List.of("Öğrenci"));
            held.forEach(s -> head.add(DAY_MONTH.format(dayOf(s))));
            sheet.title(courseNames.get(c)).header(head.toArray(String[]::new));
            for (Line l : lines.get(c)) {
                Object[] cells = new Object[held.size() + 1];
                cells[0] = AttendanceRules.fullName(l.student);
                for (int i = 0; i < held.size(); i++) {
                    Boolean here = l.marks.get(held.get(i).getId());
                    cells[i + 1] = here == null ? null : new Styled(here ? "✓" : "–", Format.CENTER, here ? null : Look.RED);
                }
                sheet.row(cells);
            }
            sheet.blank();
        }
        sheet.wide(2, Math.max(1, (most + GRID_COLUMNS_PER_PAGE - 1) / GRID_COLUMNS_PER_PAGE)).finish();
    }

    private static void list(XlsxSheet sheet, boolean withCourseColumn, List<AttendanceSessionEntity> found, Map<UUID, List<AttendanceEntryEntity>> bySession) {
        List<String> head = new ArrayList<>(List.of("Tarih", "Saat", "Öğrenci", "Durum", "Not", "Ay", "Gün"));
        if (withCourseColumn) {
            head.add(2, "Kurs");
        }
        sheet.list(head.toArray(String[]::new));
        for (AttendanceSessionEntity s : found) { // oldest first
            ZonedDateTime local = s.getHeldAt().atZone(AttendanceRules.ZONE);
            LocalDate day = local.toLocalDate();
            bySession.getOrDefault(s.getId(), List.of()).stream().sorted(Comparator.comparing(AttendanceEntryEntity::getStudent, AttendanceRules.BY_NAME)).forEach(e -> {
                List<Object> cells = new ArrayList<>(Arrays.asList(day, TIME.format(local.toLocalTime()), AttendanceRules.fullName(e.getStudent()),
                        e.isPresent() ? "Geldi" : "Gelmedi", e.getNote(), DuesRules.monthName(day), ExportLabels.dayOfWeek(day.getDayOfWeek().getValue())));
                if (withCourseColumn) {
                    cells.add(2, s.getCourse().getName());
                }
                sheet.row(cells.toArray());
            });
        }
        sheet.finish();
    }
}
