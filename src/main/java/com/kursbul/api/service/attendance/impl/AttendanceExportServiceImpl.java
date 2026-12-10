package com.kursbul.api.service.attendance.impl;

import static com.kursbul.api.util.attendance.AttendanceRules.exportRange;

import com.kursbul.api.dto.export.ExportFile;
import com.kursbul.api.entity.attendance.AttendanceEntryEntity;
import com.kursbul.api.entity.attendance.AttendanceSessionEntity;
import com.kursbul.api.entity.course.CourseEntity;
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
import com.kursbul.api.util.activitylog.ActivityActions;
import com.kursbul.api.util.attendance.AttendanceRules;
import com.kursbul.api.util.export.ExportNames;
import com.kursbul.api.util.export.XlsxSheet;
import com.kursbul.api.util.export.XlsxStyles;
import com.kursbul.api.util.Text;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The yoklama Excel of one course for a date range (doc 32, doc 24 style): one row per student per yoklama, sorted by date-time and then name.
 * Texts go through {@link XlsxSheet} (string cells, formula-injection guard); dates and times are on the Turkish clock.
 */
@Service
public class AttendanceExportServiceImpl implements AttendanceExportService {

    /** The most rows a file may have (the workbook is built in memory). */
    static final int MAX_ROWS = 50_000;
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm:ss");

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
        access.load(providerId);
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
        int rowCount = 0;
        try (XSSFWorkbook book = new XSSFWorkbook()) {
            XlsxStyles styles = XlsxStyles.of(book);
            XlsxSheet sheet = new XlsxSheet(book, "Yoklama", styles);
            if (withCourseColumn) {
                sheet.header("Tarih", "Saat", "Kurs", "Öğrenci", "Durum", "Not").freeze();
            } else {
                sheet.header("Tarih", "Saat", "Öğrenci", "Durum", "Not").freeze();
            }
            for (AttendanceSessionEntity s : found) { // oldest first
                ZonedDateTime local = s.getHeldAt().atZone(AttendanceRules.ZONE);
                List<AttendanceEntryEntity> rows = bySession.getOrDefault(s.getId(), List.of()).stream()
                        .sorted(Comparator.comparing(AttendanceEntryEntity::getStudent, AttendanceRules.BY_NAME)).toList();
                for (AttendanceEntryEntity e : rows) {
                    if (withCourseColumn) {
                        sheet.row(local.toLocalDate(), TIME.format(local.toLocalTime()), s.getCourse().getName(), AttendanceRules.fullName(e.getStudent()),
                                e.isPresent() ? "Geldi" : "Gelmedi", e.getNote());
                    } else {
                        sheet.row(local.toLocalDate(), TIME.format(local.toLocalTime()), AttendanceRules.fullName(e.getStudent()),
                                e.isPresent() ? "Geldi" : "Gelmedi", e.getNote());
                    }
                    rowCount++;
                }
            }
            sheet.finish();

            XlsxSheet info = new XlsxSheet(book, "Bilgi", styles);
            info.title("Kişisel veri uyarısı").row("Bu dosya kişisel veri içerir, çocuklara ait veriler de dahil.")
                    .row("Dosyayı indirdiğiniz andan itibaren KVKK kapsamında veri sorumlusu sizsiniz.")
                    .row("Dosyayı yalnızca kursun işleyişi için kullanın, yetkisiz kişilerle paylaşmayın ve işiniz bitince silin.")
                    .blank().title("Dosya")
                    .row("Kurs", course == null ? "Tüm kurslar" : course.getName())
                    .row("Başlangıç tarihi", from)
                    .row("Bitiş tarihi", last)
                    .row("Oluşturulma tarihi", today)
                    .row("Yoklama sayısı", found.size())
                    .row("Satır sayısı", rowCount)
                    .row("Saatler Türkiye saatidir (Europe/Istanbul).");
            info.finish();

            ByteArrayOutputStream out = new ByteArrayOutputStream();
            book.write(out);

            // Dates and counts only: nothing of what is in the file (doc 11).
            Map<String, Object> details = new LinkedHashMap<>();
            details.put("from", from.toString());
            details.put("to", last.toString());
            details.put("sessions", found.size());
            details.put("rowCount", rowCount);
            activity.record(Caller.accountId(), access.actorRole(providerId), providerId, null, ActivityActions.EXPORT_ATTENDANCE,
                    course == null ? ActivityActions.TARGET_PROVIDER : ActivityActions.TARGET_COURSE, course == null ? providerId : courseId, details);
            return new ExportFile(out.toByteArray(), ExportNames.attendance(course == null ? null : course.getName(), from, last), ExportFile.XLSX);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
