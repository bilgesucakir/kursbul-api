package com.kursbul.api.service.export.impl;

import com.kursbul.api.dto.export.ExportFile;
import com.kursbul.api.entity.application.ApplicationEntity;
import com.kursbul.api.entity.application.ApplicationHealthEntity;
import com.kursbul.api.entity.application.enums.ApplicationStatus;
import com.kursbul.api.entity.course.CourseEntity;
import com.kursbul.api.entity.reference.enums.CourseType;
import com.kursbul.api.exception.ApiException;
import com.kursbul.api.mapper.application.ApplicationMapper;
import com.kursbul.api.repository.application.ApplicationHealthRepository;
import com.kursbul.api.repository.application.ApplicationRepository;
import com.kursbul.api.repository.course.CourseRepository;
import com.kursbul.api.security.Caller;
import com.kursbul.api.service.activitylog.ActivityLogService;
import com.kursbul.api.service.export.ApplicantExportService;
import com.kursbul.api.service.export.support.ExportLimiter;
import com.kursbul.api.service.provider.support.ProviderAccess;
import com.kursbul.api.service.stats.support.StatsEntitlements;
import com.kursbul.api.service.stats.support.StatsEntitlements.StatsFeature;
import com.kursbul.api.util.FieldEncryptor;
import com.kursbul.api.util.StatsDays;
import com.kursbul.api.util.activitylog.ActivityActions;
import com.kursbul.api.util.export.ExportLabels;
import com.kursbul.api.util.export.ExportNames;
import com.kursbul.api.util.export.XlsxSheet;
import com.kursbul.api.util.export.XlsxSheet.Phone;
import com.kursbul.api.util.export.XlsxStyles;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The applicant / student list of one course as an Excel file (doc 10 section 2, doc 24). The file holds personal data of
 * minors, so: the caller must have acknowledged the KVKK warning, health fields are only written on request, the course
 * is looked up together with the provider of the path (a foreign course is a 404), the export is counted against the rate
 * limit, and one activity log entry records that it happened (course id, row count, flags; never a value from the file).
 * No account id or account email is read: the rows come from the application only.
 */
@Service
public class ApplicantExportServiceImpl implements ApplicantExportService {

    private static final Set<ApplicationStatus> ALL = EnumSet.complementOf(EnumSet.of(ApplicationStatus.COURSE_DELETED));

    private final CourseRepository courses;
    private final ApplicationRepository applications;
    private final ApplicationHealthRepository healthRows;
    private final ApplicationMapper mapper;
    private final FieldEncryptor encryptor;
    private final ProviderAccess access;
    private final ActivityLogService activity;
    private final ExportLimiter limiter;
    private final StatsEntitlements entitlements;
    private final Clock clock;

    public ApplicantExportServiceImpl(CourseRepository courses, ApplicationRepository applications, ApplicationHealthRepository healthRows,
                                      ApplicationMapper mapper, FieldEncryptor encryptor, ProviderAccess access, ActivityLogService activity,
                                      ExportLimiter limiter, StatsEntitlements entitlements, Clock clock) {
        this.courses = courses;
        this.applications = applications;
        this.healthRows = healthRows;
        this.mapper = mapper;
        this.encryptor = encryptor;
        this.access = access;
        this.activity = activity;
        this.limiter = limiter;
        this.entitlements = entitlements;
        this.clock = clock;
    }

    /**
     * @param statuses      which statuses to include; null or empty = every status
     * @param includeHealth height, weight (sports) and support needs; default off
     * @param acknowledged  the caller has seen the KVKK warning (the provider becomes the data controller of the file)
     */
    @Override
    @Transactional
    public ExportFile applicants(UUID providerId, UUID courseId, Set<ApplicationStatus> statuses, boolean includeHealth, boolean acknowledged) {
        if (!acknowledged) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "KVKK_ACKNOWLEDGEMENT_REQUIRED",
                    "Confirm that you have read the KVKK warning (acknowledgeKvkk=true). The file contains personal data and you become its data controller.");
        }
        access.load(providerId);
        entitlements.requireStats(providerId, StatsFeature.EXPORTS);
        CourseEntity course = courses.findByIdAndProvider_Id(courseId, providerId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "COURSE_NOT_FOUND", "Course not found."));
        Set<ApplicationStatus> wanted = statuses == null || statuses.isEmpty() ? ALL : EnumSet.copyOf(statuses);
        limiter.check();

        List<ApplicationEntity> rows = applications.findByCourse_IdAndStatusInOrderBySubmittedAtAscIdAsc(courseId, wanted);
        Map<UUID, ApplicationHealthEntity> health = new HashMap<>();
        if (includeHealth && !rows.isEmpty()) {
            healthRows.findAllById(rows.stream().map(ApplicationEntity::getId).toList()).forEach(h -> health.put(h.getId(), h));
        }

        boolean sports = course.getType() == CourseType.SPORTS;
        boolean education = course.getType() == CourseType.EDUCATION;
        LocalDate today = mapper.today();

        try (XSSFWorkbook book = new XSSFWorkbook()) {
            XlsxStyles styles = XlsxStyles.of(book);
            XlsxSheet sheet = new XlsxSheet(book, "Başvurular", styles);
            List<String> head = new ArrayList<>(List.of("Ad Soyad", education ? "Yaş / Sınıf" : "Yaş"));
            if (sports) {
                head.add("Cinsiyet");
            }
            head.addAll(List.of("Başvuran", "Veli / vasi adı soyadı", "Veli / vasi telefonu", "Başvuranın telefonu", "Durum", "Başvuru tarihi", "Kabul tarihi"));
            if (includeHealth) {
                if (sports) {
                    head.addAll(List.of("Boy (cm)", "Kilo (kg)"));
                }
                head.addAll(List.of("Destek ihtiyacı", "Destek ihtiyacı açıklaması"));
            }
            sheet.header(head.toArray(String[]::new)).freeze();

            for (ApplicationEntity a : rows) {
                int age = ApplicationMapper.ageOn(a.getApplicantBirthDate(), today);
                boolean minor = age < 18;
                List<Object> cells = new ArrayList<>();
                cells.add(a.getApplicantFirstName() + " " + a.getApplicantLastName());
                cells.add(education && a.getApplicantGrade() != null ? ExportLabels.grade(a.getApplicantGrade()) : (Object) age);
                if (sports) {
                    cells.add(ExportLabels.gender(a.getApplicantGender()));
                }
                cells.add(ExportLabels.relationship(a.getRelationship()));
                boolean guardian = minor && a.getGuardianFirstName() != null;
                cells.add(guardian ? a.getGuardianFirstName() + " " + a.getGuardianLastName() : null);
                cells.add(guardian ? new Phone(a.getGuardianPhone()) : null);
                cells.add(a.getApplicantPhone() == null ? null : new Phone(a.getApplicantPhone()));
                cells.add(ExportLabels.status(a.getStatus()));
                cells.add(day(a.getSubmittedAt()));
                cells.add(day(a.getAcceptedAt()));
                if (includeHealth) {
                    ApplicationHealthEntity h = health.get(a.getId());
                    if (sports) {
                        cells.add(h == null ? null : h.getHeightCm());
                        cells.add(h == null ? null : h.getWeightKg());
                    }
                    cells.add(h == null ? null : Boolean.TRUE.equals(h.getHasSupportNeeds()));
                    cells.add(h == null ? null : supportText(h));
                }
                sheet.row(cells.toArray());
            }
            sheet.finish();

            XlsxSheet info = new XlsxSheet(book, "Bilgi", styles);
            info.title("Kişisel veri uyarısı").row("Bu dosya kişisel veri içerir, çocuklara ait veriler de dahil.")
                    .row("Dosyayı indirdiğiniz andan itibaren KVKK kapsamında veri sorumlusu sizsiniz.")
                    .row("Dosyayı yalnızca kursun işleyişi için kullanın, yetkisiz kişilerle paylaşmayın ve işiniz bitince silin.")
                    .blank().title("Dosya")
                    .row("Kurs", course.getName())
                    .row("Oluşturulma tarihi", today)
                    .row("Satır sayısı", rows.size())
                    .row("Sağlık bilgileri", includeHealth)
                    .row("Durumlar", String.join(", ", wanted.stream().map(ExportLabels::status).toList()));
            info.finish();

            ByteArrayOutputStream out = new ByteArrayOutputStream();
            book.write(out);

            // Names, numbers and flags only: nothing of what is in the file (doc 11).
            Map<String, Object> details = new LinkedHashMap<>();
            details.put("rowCount", rows.size());
            details.put("includeHealth", includeHealth);
            details.put("statuses", wanted.stream().map(Enum::name).toList());
            activity.record(Caller.accountId(), access.actorRole(providerId), providerId, null, ActivityActions.EXPORT_APPLICANTS,
                    ActivityActions.TARGET_COURSE, courseId, details);
            return new ExportFile(out.toByteArray(), ExportNames.applicants(course.getName(), today), ExportFile.XLSX);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private String supportText(ApplicationHealthEntity h) {
        if (h.getSupportNeedsText() == null) {
            return null;
        }
        try {
            return encryptor.decrypt(h.getSupportNeedsText());
        } catch (FieldEncryptor.FieldDecryptionException e) {
            return "(okunamadı)";
        }
    }

    private static LocalDate day(Instant at) {
        return at == null ? null : at.atZone(StatsDays.ZONE).toLocalDate();
    }
}
