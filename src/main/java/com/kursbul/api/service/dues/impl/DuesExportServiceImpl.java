package com.kursbul.api.service.dues.impl;

import static com.kursbul.api.util.attendance.AttendanceRules.exportRange;

import com.kursbul.api.dto.export.ExportFile;
import com.kursbul.api.entity.course.CourseEntity;
import com.kursbul.api.entity.course.enums.BillingPeriod;
import com.kursbul.api.entity.dues.DuesPaymentEntity;
import com.kursbul.api.entity.dues.enums.DuesStatus;
import com.kursbul.api.entity.provider.ProviderEntity;
import com.kursbul.api.entity.student.CourseEnrolmentEntity;
import com.kursbul.api.entity.student.StudentEntity;
import com.kursbul.api.exception.ApiException;
import com.kursbul.api.repository.course.CourseRepository;
import com.kursbul.api.repository.dues.DuesPaymentRepository;
import com.kursbul.api.security.Caller;
import com.kursbul.api.service.activitylog.ActivityLogService;
import com.kursbul.api.service.dues.DuesExportService;
import com.kursbul.api.service.export.support.ExportLimiter;
import com.kursbul.api.service.provider.support.ProviderAccess;
import com.kursbul.api.service.stats.support.StatsEntitlements;
import com.kursbul.api.service.stats.support.StatsEntitlements.StatsFeature;
import com.kursbul.api.util.StatsDays;
import com.kursbul.api.util.Text;
import com.kursbul.api.util.activitylog.ActivityActions;
import com.kursbul.api.util.attendance.AttendanceRules;
import com.kursbul.api.util.dues.DuesRules;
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
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The aidat Excel (doc 33, doc 24 sections 4a and 11): the page "Özet" with filters and a chart, "Öğrenci ve ay" (who has a record for which month)
 * and the list "Aidat", one row per record paid in the range, any status, sorted by payment date, period, then student name. Texts
 * go through {@link XlsxSheet} (string cells, formula-injection guard); the amount is a number cell.
 */
@Service
public class DuesExportServiceImpl implements DuesExportService {

    /** The most rows a file may have (the workbook is built in memory). */
    static final int MAX_ROWS = 50_000;

    private final CourseRepository courses;
    private final DuesPaymentRepository payments;
    private final ProviderAccess access;
    private final ActivityLogService activity;
    private final ExportLimiter limiter;
    private final StatsEntitlements entitlements;
    private final Clock clock;

    public DuesExportServiceImpl(CourseRepository courses, DuesPaymentRepository payments, ProviderAccess access, ActivityLogService activity,
                                 ExportLimiter limiter, StatsEntitlements entitlements, Clock clock) {
        this.courses = courses;
        this.payments = payments;
        this.access = access;
        this.activity = activity;
        this.limiter = limiter;
        this.entitlements = entitlements;
        this.clock = clock;
    }

    @Override
    @Transactional
    public ExportFile export(UUID providerId, UUID courseId, LocalDate from, LocalDate to, boolean acknowledged) {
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
        if (from.isBefore(DuesRules.EARLIEST_DAY) || ChronoUnit.DAYS.between(from, last) + 1 > DuesRules.MAX_EXPORT_DAYS) {
            throw exportRange("The range is at most " + DuesRules.MAX_EXPORT_DAYS + " days, from 2000 on.");
        }
        ProviderEntity provider = access.load(providerId);
        entitlements.requireStats(providerId, StatsFeature.EXPORTS);
        CourseEntity course = courseId == null ? null : courses.findByIdAndProvider_Id(courseId, providerId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "COURSE_NOT_FOUND", "Course not found."));
        limiter.check();

        long count = course == null ? payments.countOfProvider(providerId, from, last) : payments.countOfCourse(courseId, from, last);
        if (count > MAX_ROWS) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "EXPORT_TOO_LARGE", "Too many rows for one file. Choose a shorter range.");
        }
        List<DuesPaymentEntity> rows = course == null ? payments.exportOfProvider(providerId, from, last) : payments.exportOfCourse(courseId, from, last);
        rows = rows.stream().sorted(Comparator.comparing(DuesPaymentEntity::getPaidOn)
                .thenComparing(DuesPaymentEntity::getPeriodStart)
                .thenComparing(DuesPaymentEntity::getStudent, AttendanceRules.BY_NAME)
                .thenComparing(DuesPaymentEntity::getId)).toList();

        LocalDate today = StatsDays.today(clock);
        List<DuesPaymentEntity> recorded = rows.stream().filter(d -> d.getStatus() == DuesStatus.RECORDED).toList();
        BigDecimal total = recorded.stream().map(DuesPaymentEntity::getAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
        List<LocalDate> gridMonths = ExportSupport.months(from, last.isAfter(today) ? today : last);
        List<Line> lines = gridMonths.isEmpty() ? List.of() : lines(providerId, courseId, gridMonths);
        try (XlsxBook book = new XlsxBook()) {
            workbook(book, provider.getName() + "  |  " + (course == null ? "Tüm kurslar" : course.getName()) + "  |  " + ExportSupport.range(from, last),
                    rows, lines, gridMonths);
            book.info().row("Kurs", course == null ? "Tüm kurslar" : course.getName())
                    .row("Başlangıç tarihi (ödeme tarihine göre)", from)
                    .row("Bitiş tarihi", last)
                    .row("Oluşturulma tarihi", today)
                    .row("Satır sayısı", rows.size())
                    .row("Kayıtlı (iptal edilmemiş) satır sayısı", recorded.size())
                    .row("Kayıtlı toplam tutar (TRY)", total)
                    .text("Bu dosya kurumun tuttuğu kayıtların dökümüdür; resmi bir belge değildir.")
                    .finish();
            byte[] bytes = book.bytes();

            // Dates and counts only: nothing of what is in the file (doc 11).
            Map<String, Object> details = new LinkedHashMap<>();
            details.put("from", from.toString());
            details.put("to", last.toString());
            details.put("rowCount", rows.size());
            activity.record(Caller.accountId(), access.actorRole(providerId), providerId, null, ActivityActions.EXPORT_DUES,
                    course == null ? ActivityActions.TARGET_PROVIDER : ActivityActions.TARGET_COURSE, course == null ? providerId : courseId, details);
            return new ExportFile(bytes, ExportNames.dues(course == null ? null : course.getName(), today), ExportFile.XLSX);
        }
    }

    /** One student in one monthly course: the recorded amount per month, and the months that should have a record. */
    private static final class Line {
        private final StudentEntity student;
        private final CourseEntity course;
        private final Map<LocalDate, BigDecimal> paid = new HashMap<>();
        private final Set<LocalDate> due = new HashSet<>();

        private Line(StudentEntity student, CourseEntity course) {
            this.student = student;
            this.course = course;
        }

        private boolean missing(LocalDate month) {
            return due.contains(month) && !paid.containsKey(month);
        }
    }

    /**
     * Who has a record for which month, monthly courses only. It looks at the month a record is for, not at the payment date: October's aidat paid in
     * September is not "missing". A month is due by the rule of the app's "not recorded" list ({@link DuesRules#windowOf}).
     */
    private List<Line> lines(UUID providerId, UUID courseId, List<LocalDate> months) {
        LocalDate lo = months.getFirst();
        LocalDate hi = months.getLast();
        Map<String, Line> lines = new HashMap<>();
        for (CourseEnrolmentEntity e : payments.enrolmentsOfProvider(providerId, BillingPeriod.MONTHLY, lo, DuesRules.periodEnd(BillingPeriod.MONTHLY, hi))) {
            if (courseId != null && !courseId.equals(e.getCourse().getId()) || !DuesRules.hasDues(e.getCourse())) {
                continue;
            }
            Line line = lines.computeIfAbsent(e.getCourse().getId() + "/" + e.getStudent().getId(), k -> new Line(e.getStudent(), e.getCourse()));
            for (LocalDate month : months) {
                DuesRules.Window window = DuesRules.windowOf(BillingPeriod.MONTHLY, month, e);
                if (window != null && DuesRules.overlaps(e, window)) {
                    line.due.add(month);
                }
            }
        }
        for (DuesPaymentEntity d : payments.recordedOfProvider(providerId, BillingPeriod.MONTHLY, lo, hi)) {
            if (courseId == null || courseId.equals(d.getCourse().getId())) {
                lines.computeIfAbsent(d.getCourse().getId() + "/" + d.getStudent().getId(), k -> new Line(d.getStudent(), d.getCourse()))
                        .paid.merge(d.getPeriodStart(), d.getAmount(), BigDecimal::add);
            }
        }
        return lines.values().stream().filter(l -> !l.due.isEmpty() || !l.paid.isEmpty())
                .sorted(Comparator.comparing((Line l) -> Text.fold(l.course.getName())).thenComparing(l -> l.course.getId())
                        .thenComparing(l -> l.student, AttendanceRules.BY_NAME)).toList();
    }

    private static void workbook(XlsxBook book, String subtitle, List<DuesPaymentEntity> rows, List<Line> lines, List<LocalDate> gridMonths) {
        Map<UUID, String> byId = new LinkedHashMap<>(); // the courses by name
        List<CourseEntity> all = new ArrayList<>(rows.stream().map(DuesPaymentEntity::getCourse).toList());
        lines.forEach(l -> all.add(l.course));
        all.stream().sorted(Comparator.comparing((CourseEntity c) -> Text.fold(c.getName())).thenComparing(CourseEntity::getId))
                .forEach(c -> byId.putIfAbsent(c.getId(), c.getName()));
        List<UUID> courseIds = new ArrayList<>(byId.keySet());
        List<String> courseNames = XlsxCalc.labels("Tüm kurslar", new ArrayList<>(byId.values()));
        boolean anyMissing = lines.stream().anyMatch(l -> gridMonths.stream().anyMatch(l::missing));
        LocalDate first = rows.isEmpty() ? null : rows.getFirst().getPaidOn();
        LocalDate latest = rows.isEmpty() ? null : rows.getLast().getPaidOn();
        if (anyMissing) { // the missing ones can be of a month without any payment
            first = first == null || gridMonths.getFirst().isBefore(first) ? gridMonths.getFirst() : first;
            latest = latest == null || gridMonths.getLast().isAfter(latest) ? gridMonths.getLast() : latest;
        }
        List<LocalDate> months = ExportSupport.months(first, latest);

        // The courses with the most money get their own column; the others share the last one.
        Map<UUID, BigDecimal> money = new HashMap<>();
        rows.stream().filter(d -> d.getStatus() == DuesStatus.RECORDED).forEach(d -> money.merge(d.getCourse().getId(), d.getAmount(), BigDecimal::add));
        int own = courseIds.size() <= XlsxChart.COURSE_COLOURS.size() ? courseIds.size() : XlsxChart.COURSE_COLOURS.size() - 1;
        Set<UUID> top = new HashSet<>(courseIds.stream().sorted(Comparator.comparing((UUID id) -> money.getOrDefault(id, BigDecimal.ZERO), Collections.reverseOrder()))
                .limit(own).toList());
        List<String> columns = new ArrayList<>();
        Map<UUID, Integer> columnOf = new HashMap<>();
        for (int i = 0; i < courseIds.size(); i++) {
            if (top.contains(courseIds.get(i))) {
                columns.add(courseNames.get(i));
                columnOf.put(courseIds.get(i), columns.size());
            }
        }
        if (own < courseIds.size()) {
            columns.add("Diğer kurslar");
        }

        XlsxSummary summary = book.summary(30, 28, 20, 22, 20, 20, 16);
        XlsxCalc calc = book.calc(3, 5); // course, month, column of the table -> amount, records, different amounts, cancelled, missing
        for (DuesPaymentEntity d : rows) {
            int[] key = {courseIds.indexOf(d.getCourse().getId()) + 1, months.indexOf(d.getPaidOn().withDayOfMonth(1)) + 1,
                    columnOf.getOrDefault(d.getCourse().getId(), columns.size())};
            if (d.getStatus() == DuesStatus.CANCELLED) {
                calc.add(3, 1, key);
                continue;
            }
            calc.add(0, d.getAmount().doubleValue(), key);
            calc.add(1, 1, key);
            calc.add(2, d.isDifferentAmountEntered() ? 1 : 0, key);
        }
        for (Line l : lines) {
            for (LocalDate month : gridMonths) {
                if (l.missing(month)) {
                    calc.add(4, 1, courseIds.indexOf(l.course.getId()) + 1, months.indexOf(month) + 1, columnOf.getOrDefault(l.course.getId(), columns.size()));
                }
            }
        }
        calc.write();
        summary(summary.banner("Aidat özeti", subtitle), calc, courseNames, columns, own, months, !lines.isEmpty());
        if (!lines.isEmpty()) {
            grid(book.sheet("Öğrenci ve ay"), lines, gridMonths);
        }
        list(book.sheet("Aidat"), rows);
    }

    private static void summary(XlsxSummary page, XlsxCalc calc, List<String> courseNames, List<String> columns, int own, List<LocalDate> months, boolean monthly) {
        int boxes = page.next();
        List<String> monthNames = months.stream().map(DuesRules::monthName).toList();
        When course = page.filter(calc, 0, "Kurs seçin", "Tüm kurslar", courseNames);
        When month = page.filter(calc, 1, "Ay seçin", "Tüm aylar", monthNames);
        if (page.next() > boxes) {
            page.filterHint(boxes, "Sarı kutudan seçin; bu sayfadaki sayılar ve grafik değişir.").skip(1);
        }
        int numbers = page.next() + 1;
        List<Card> cards = new ArrayList<>(List.of(new Card("Toplanan tutar", calc.sum(0, course, month), Format.MONEY),
                new Card("Ödeme kaydı", calc.sum(1, course, month), Format.INT),
                new Card("Ortalama tutar", XlsxFormula.share(new Ref(numbers, 0), new Ref(numbers, 1)), Format.MONEY)));
        if (monthly) {
            cards.add(new Card("Kaydı olmayan ay", calc.sum(4, course, month), Format.INT));
        }
        cards.add(new Card("Farklı tutarlı kayıt", calc.sum(2, course, month), Format.INT));
        cards.add(new Card("İptal edilen kayıt", calc.sum(3, course, month), Format.INT));
        page.cards(cards.toArray(Card[]::new));
        if (monthly) {
            page.note("Kaydı olmayan ay: aylık kurslarda, öğrencinin aidat dönemi başladığı hâlde kaydı bulunmayan aylar. Kimler olduğu Öğrenci ve ay sayfasında kırmızı.").skip(1);
        }
        if (months.isEmpty()) {
            page.note("Bu tarih aralığında aidat kaydı yok.");
            return;
        }
        int top = page.tableTop();
        int last = top + months.size() - 1;
        boolean several = columns.size() > 1;
        List<Object[]> rows = new ArrayList<>();
        for (int m = 0; m < months.size(); m++) {
            Object[] row = new Object[columns.size() + (several ? 2 : 1)];
            row[0] = monthNames.get(m);
            for (int c = 0; c < columns.size(); c++) {
                row[c + 1] = calc.sum(0, When.is(1, m + 1), When.is(2, c + 1), course, month);
            }
            if (several) {
                row[columns.size() + 1] = new Styled(XlsxFormula.sum(new Ref(top + m, 1), new Ref(top + m, columns.size())), Format.MONEY, Look.BOLD);
            }
            rows.add(row);
        }
        List<String> head = new ArrayList<>(List.of("Ödeme ayı"));
        head.addAll(columns);
        if (several) {
            head.add("Toplam");
        }
        Object[] total = new Object[head.size()];
        total[0] = "Toplam";
        for (int c = 1; c < head.size(); c++) {
            total[c] = XlsxFormula.sum(new Ref(top, c), new Ref(last, c));
        }
        page.table(several ? "Aylara ve kurslara göre toplanan tutar" : "Aylara göre toplanan tutar", head, Collections.nCopies(head.size() - 1, Format.MONEY), rows, total);
        List<Series> series = new ArrayList<>();
        for (int c = 0; c < columns.size(); c++) {
            series.add(new Series(columns.get(c), c + 1, c < own ? XlsxChart.COURSE_COLOURS.get(c) : XlsxChart.REST));
        }
        page.chart(new XlsxChart("Aylara göre toplanan tutar (₺)", false, true, false, top, last, series, 0), 0, page.next(), 5, page.next() + 18);
    }

    private static void grid(XlsxSheet sheet, List<Line> lines, List<LocalDate> months) {
        sheet.banner("Kim hangi ayı ödedi", "Kırmızı: o ay için aidat kaydı yok. Boş: öğrencinin o ay aidat dönemi yok. Yalnızca aylık kurslar; aidatın ait olduğu aya bakar, tutarlar ₺.",
                Math.max(months.size() + 3, 8));
        List<String> head = new ArrayList<>(List.of("Öğrenci", "Kurs"));
        months.forEach(m -> head.add(DuesRules.monthName(m)));
        head.add("Toplam");
        sheet.list(head.toArray(String[]::new));
        BigDecimal[] totals = new BigDecimal[months.size() + 1];
        Arrays.fill(totals, BigDecimal.ZERO);
        for (Line l : lines) {
            Object[] cells = new Object[head.size()];
            cells[0] = AttendanceRules.fullName(l.student);
            cells[1] = l.course.getName();
            BigDecimal sum = BigDecimal.ZERO;
            for (int m = 0; m < months.size(); m++) {
                BigDecimal paid = l.paid.get(months.get(m));
                if (paid != null) {
                    sum = sum.add(paid);
                    totals[m] = totals[m].add(paid);
                    cells[m + 2] = Styled.of(paid, Format.MONEY);
                } else if (l.missing(months.get(m))) {
                    cells[m + 2] = new Styled(BigDecimal.ZERO, Format.MONEY, Look.RED);
                }
            }
            totals[months.size()] = totals[months.size()].add(sum);
            cells[months.size() + 2] = new Styled(sum, Format.MONEY, Look.BOLD);
            sheet.row(cells);
        }
        sheet.endList();
        Object[] total = new Object[head.size()];
        total[0] = "Toplam";
        for (int i = 0; i < totals.length; i++) {
            total[i + 2] = Styled.of(totals[i], Format.MONEY);
        }
        sheet.totalRow(total).finish();
    }

    private static void list(XlsxSheet sheet, List<DuesPaymentEntity> rows) {
        sheet.list("Dönem", "Öğrenci", "Kurs", "Tutar", "Farklı tutar", "Ödeme tarihi", "Not", "Durum", "İptal nedeni");
        for (DuesPaymentEntity d : rows) {
            boolean cancelled = d.getStatus() == DuesStatus.CANCELLED;
            Object[] cells = {DuesRules.periodText(d.getBillingPeriod(), d.getPeriodStart(), d.getPeriodLabel()), AttendanceRules.fullName(d.getStudent()),
                    d.getCourse().getName(), Styled.of(d.getAmount(), Format.MONEY_EXACT), d.isDifferentAmountEntered(), d.getPaidOn(), d.getNote(),
                    cancelled ? "İptal edildi" : "Kayıtlı", d.getCancelReason()};
            if (cancelled) {
                sheet.greyRow(cells);
            } else {
                sheet.row(cells);
            }
        }
        sheet.finish();
    }
}
