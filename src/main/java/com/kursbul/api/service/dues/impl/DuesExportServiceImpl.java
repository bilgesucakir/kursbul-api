package com.kursbul.api.service.dues.impl;

import static com.kursbul.api.util.attendance.AttendanceRules.exportRange;

import com.kursbul.api.dto.export.ExportFile;
import com.kursbul.api.entity.course.CourseEntity;
import com.kursbul.api.entity.course.enums.BillingPeriod;
import com.kursbul.api.entity.dues.DuesPaymentEntity;
import com.kursbul.api.entity.dues.enums.DuesStatus;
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
import com.kursbul.api.util.activitylog.ActivityActions;
import com.kursbul.api.util.attendance.AttendanceRules;
import com.kursbul.api.util.dues.DuesRules;
import com.kursbul.api.util.export.ExportNames;
import com.kursbul.api.util.export.XlsxSheet;
import com.kursbul.api.util.export.XlsxStyles;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The aidat Excel (doc 33, doc 24 style): one row per record paid in the range, any status, sorted by payment date, period, then student name. Texts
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
        access.load(providerId);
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
        BigDecimal total = BigDecimal.ZERO;
        int recorded = 0;
        try (XSSFWorkbook book = new XSSFWorkbook()) {
            XlsxStyles styles = XlsxStyles.of(book);
            XlsxSheet sheet = new XlsxSheet(book, "Aidat", styles);
            sheet.header("Dönem", "Öğrenci", "Kurs", "Tutar", "Farklı tutar", "Ödeme tarihi", "Not", "Durum", "İptal nedeni").freeze();
            for (DuesPaymentEntity d : rows) {
                boolean cancelled = d.getStatus() == DuesStatus.CANCELLED;
                if (!cancelled) {
                    total = total.add(d.getAmount());
                    recorded++;
                }
                sheet.row(DuesRules.periodText(d.getBillingPeriod(), d.getPeriodStart(), d.getPeriodLabel()), AttendanceRules.fullName(d.getStudent()),
                        d.getCourse().getName(), d.getAmount(), d.isDifferentAmountEntered(), d.getPaidOn(), d.getNote(),
                        cancelled ? "İptal edildi" : "Kayıtlı", d.getCancelReason());
            }
            sheet.finish();

            XlsxSheet info = new XlsxSheet(book, "Bilgi", styles);
            info.title("Kişisel veri uyarısı").row("Bu dosya kişisel veri içerir, çocuklara ait veriler de dahil.")
                    .row("Dosyayı indirdiğiniz andan itibaren KVKK kapsamında veri sorumlusu sizsiniz.")
                    .row("Dosyayı yalnızca kursun işleyişi için kullanın, yetkisiz kişilerle paylaşmayın ve işiniz bitince silin.")
                    .blank().title("Dosya")
                    .row("Kurs", course == null ? "Tüm kurslar" : course.getName())
                    .row("Başlangıç tarihi (ödeme tarihine göre)", from)
                    .row("Bitiş tarihi", last)
                    .row("Oluşturulma tarihi", today)
                    .row("Satır sayısı", rows.size())
                    .row("Kayıtlı (iptal edilmemiş) satır sayısı", recorded)
                    .row("Kayıtlı toplam tutar (TRY)", total)
                    .row("Bu dosya kurumun tuttuğu kayıtların dökümüdür; resmi bir belge değildir.");
            info.finish();

            ByteArrayOutputStream out = new ByteArrayOutputStream();
            book.write(out);

            // Dates and counts only: nothing of what is in the file (doc 11).
            Map<String, Object> details = new LinkedHashMap<>();
            details.put("from", from.toString());
            details.put("to", last.toString());
            details.put("rowCount", rows.size());
            activity.record(Caller.accountId(), access.actorRole(providerId), providerId, null, ActivityActions.EXPORT_DUES,
                    course == null ? ActivityActions.TARGET_PROVIDER : ActivityActions.TARGET_COURSE, course == null ? providerId : courseId, details);
            return new ExportFile(out.toByteArray(), ExportNames.dues(course == null ? null : course.getName(), from, last), ExportFile.XLSX);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
