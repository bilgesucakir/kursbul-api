package com.kursbul.api.service.export.impl;

import static com.kursbul.api.util.export.ExportSupport.periodDetails;

import com.kursbul.api.dto.export.ExportFile;
import com.kursbul.api.dto.stats.ApplicationStatsResponse;
import com.kursbul.api.dto.stats.FunnelResponse;
import com.kursbul.api.dto.stats.FunnelResponse.Numbers;
import com.kursbul.api.dto.stats.OverviewResponse;
import com.kursbul.api.dto.stats.OverviewResponse.CourseRow;
import com.kursbul.api.dto.stats.PrivateBucket;
import com.kursbul.api.dto.stats.PrivateCount;
import com.kursbul.api.dto.stats.StatsFilter;
import com.kursbul.api.dto.stats.StatsPeriod;
import com.kursbul.api.dto.stats.WhoAppliesResponse;
import com.kursbul.api.entity.application.enums.ApplicationStatus;
import com.kursbul.api.security.Caller;
import com.kursbul.api.service.activitylog.ActivityLogService;
import com.kursbul.api.service.export.StatsExportService;
import com.kursbul.api.service.export.support.ExportLimiter;
import com.kursbul.api.service.provider.support.ProviderAccess;
import com.kursbul.api.service.stats.ApplicationStatsService;
import com.kursbul.api.service.stats.FunnelStatsService;
import com.kursbul.api.service.stats.FunnelStatsService.Granularity;
import com.kursbul.api.service.stats.OverviewStatsService;
import com.kursbul.api.service.stats.WhoAppliesStatsService;
import com.kursbul.api.service.stats.support.StatsEntitlements;
import com.kursbul.api.service.stats.support.StatsEntitlements.StatsFeature;
import com.kursbul.api.util.activitylog.ActivityActions;
import com.kursbul.api.util.export.ExportLabels;
import com.kursbul.api.util.export.ExportNames;
import com.kursbul.api.util.export.XlsxSheet;
import com.kursbul.api.util.export.XlsxStyles;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The raw stats as an Excel file (doc 10 section 2, doc 24). It calls the same stats services as the JSON endpoints and
 * writes what they return, so the numbers are the same (and the groups under 5 of "who applies" are written as "&lt;5").
 * No personal data: the stats are aggregates.
 */
@Service
public class StatsExportServiceImpl implements StatsExportService {

    private static final StatsFilter ALL_COURSES = new StatsFilter(null, null, null);

    private final OverviewStatsService overview;
    private final FunnelStatsService funnel;
    private final ApplicationStatsService applications;
    private final WhoAppliesStatsService whoApplies;
    private final StatsEntitlements entitlements;
    private final ProviderAccess access;
    private final ActivityLogService activity;
    private final ExportLimiter limiter;
    private final Clock clock;

    public StatsExportServiceImpl(OverviewStatsService overview, FunnelStatsService funnel, ApplicationStatsService applications,
                                  WhoAppliesStatsService whoApplies, StatsEntitlements entitlements, ProviderAccess access,
                                  ActivityLogService activity, ExportLimiter limiter, Clock clock) {
        this.overview = overview;
        this.funnel = funnel;
        this.applications = applications;
        this.whoApplies = whoApplies;
        this.entitlements = entitlements;
        this.access = access;
        this.activity = activity;
        this.limiter = limiter;
        this.clock = clock;
    }

    @Override
    @Transactional
    public ExportFile stats(UUID providerId, LocalDate from, LocalDate to) {
        access.load(providerId);
        entitlements.requireStats(providerId, StatsFeature.EXPORTS);
        StatsPeriod period = StatsPeriod.resolve(from, to, clock);
        limiter.check();

        OverviewResponse ov = overview.overview(providerId, period.from(), period.to(), ALL_COURSES);
        FunnelResponse fu = funnel.funnel(providerId, period.from(), period.to(), ALL_COURSES, Granularity.MONTH);
        ApplicationStatsResponse ap = applications.applications(providerId, period.from(), period.to(), ALL_COURSES);
        WhoAppliesResponse who = whoApplies.whoApplies(providerId, period.from(), period.to(), ALL_COURSES);

        try (XSSFWorkbook book = new XSSFWorkbook()) {
            XlsxStyles styles = XlsxStyles.of(book);
            overviewSheet(book, styles, period, ov);
            funnelCourseSheet(book, styles, fu);
            funnelMonthSheet(book, styles, providerId, period, fu, ov);
            applicationsSheet(book, styles, ap);
            retentionSheet(book, styles, ap);
            whoSheet(book, styles, who);

            ByteArrayOutputStream out = new ByteArrayOutputStream();
            book.write(out);
            activity.record(Caller.accountId(), access.actorRole(providerId), providerId, null, ActivityActions.EXPORT_STATS,
                    ActivityActions.TARGET_PROVIDER, providerId, periodDetails(period));
            return new ExportFile(out.toByteArray(), ExportNames.stats(period.from(), period.to()), ExportFile.XLSX);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    // ---------------------------------------------------------------- sheets

    private void overviewSheet(XSSFWorkbook book, XlsxStyles styles, StatsPeriod period, OverviewResponse ov) {
        XlsxSheet s = new XlsxSheet(book, "Kurs özeti", styles);
        s.title("Dönem: " + period.from() + " - " + period.to()).blank();
        s.header("Kurs", "Tür", "Durum", "Kontenjan", "Kabul edilen (uygulama ile)", "Başvuru (dönemde)", "Gönderildi", "İncelemede",
                "Denemeye davetli", "Reddedilen (dönemde)", "Ayrılan / çıkarılan (dönemde)", "Sayfa görüntüleme", "Popülerlik sırası",
                "Red: " + ExportLabels.rejectionReason("DID_NOT_ATTEND_TRYOUT"), "Red: " + ExportLabels.rejectionReason("AGE_NOT_SUITABLE"),
                "Red: " + ExportLabels.rejectionReason("TRYOUT_RESULT"), "Red: " + ExportLabels.rejectionReason("COURSE_FULL"),
                "Red: " + ExportLabels.rejectionReason("OTHER"), "Red: " + ExportLabels.rejectionReason("NONE"));
        s.freeze();
        for (CourseRow c : ov.courses()) {
            Map<String, Long> r = c.rejected().byReason();
            s.row(c.name(), ExportLabels.courseType(c.type()), c.status().name().equals("PUBLISHED") ? "Yayında" : "Arşivde", c.capacity(), c.acceptedViaApp(), c.applications(), c.submitted(),
                    c.inReview(), c.waitingForTryout(), c.rejected().total(), c.leftOrRemoved(), c.pageViews(), c.popularityRank(),
                    r.get("DID_NOT_ATTEND_TRYOUT"), r.get("AGE_NOT_SUITABLE"), r.get("TRYOUT_RESULT"), r.get("COURSE_FULL"), r.get("OTHER"), r.get("NONE"));
        }
        OverviewResponse.Totals t = ov.totals();
        s.row("Toplam", null, null, t.capacity(), t.acceptedViaApp(), t.applications(), t.submitted(), t.inReview(), t.waitingForTryout(),
                t.rejected(), t.leftOrRemoved(), t.pageViews());
        s.finish();
    }

    private static final String[] FUNNEL_COLUMNS = {"Gösterim", "Sayfa görüntüleme", "İletişim dokunuşu", "Başvuru başlatma", "Başvuru",
            "Görüntüleme oranı", "İletişim oranı", "Başvuru başlatma oranı", "Başvuru oranı", "Gönderim oranı"};

    private static Object[] funnelCells(Numbers n) {
        return new Object[]{n.impressions(), n.pageViews(), n.contactTaps(), n.applyStarts(), n.applications(), n.rates().viewRate(),
                n.rates().contactRate(), n.rates().applyStartRate(), n.rates().applicationRate(), n.rates().submitRate()};
    }

    private static Object[] prepend(Object[] head, Object[] tail) {
        Object[] all = new Object[head.length + tail.length];
        System.arraycopy(head, 0, all, 0, head.length);
        System.arraycopy(tail, 0, all, head.length, tail.length);
        return all;
    }

    private static String[] prepend(String[] head, String[] tail) {
        List<String> all = new ArrayList<>(List.of(head));
        all.addAll(List.of(tail));
        return all.toArray(String[]::new);
    }

    private void funnelCourseSheet(XSSFWorkbook book, XlsxStyles styles, FunnelResponse fu) {
        XlsxSheet s = new XlsxSheet(book, "Huni - kurs", styles);
        s.title("Dönem: " + fu.period().from() + " - " + fu.period().to() + " (önceki dönem: " + fu.previousPeriod().from() + " - " + fu.previousPeriod().to() + ")").blank();
        String[] previous = {"Önceki dönem: Gösterim", "Önceki dönem: Sayfa görüntüleme", "Önceki dönem: İletişim dokunuşu", "Önceki dönem: Başvuru başlatma", "Önceki dönem: Başvuru"};
        s.header(prepend(prepend(new String[]{"Kurs"}, FUNNEL_COLUMNS), previous)).freeze();
        for (FunnelResponse.CourseFunnel c : fu.courses()) {
            s.row(prepend(prepend(new Object[]{c.name()}, funnelCells(c.current())), previousCells(c.previous())));
        }
        s.row(prepend(prepend(new Object[]{"Toplam"}, funnelCells(fu.total())), previousCells(fu.previousTotal())));
        s.finish();
    }

    private static Object[] previousCells(Numbers n) {
        return new Object[]{n.impressions(), n.pageViews(), n.contactTaps(), n.applyStarts(), n.applications()};
    }

    private void funnelMonthSheet(XSSFWorkbook book, XlsxStyles styles, UUID providerId, StatsPeriod period, FunnelResponse fu, OverviewResponse ov) {
        XlsxSheet s = new XlsxSheet(book, "Huni - aylık", styles);
        s.title("Dönem: " + period.from() + " - " + period.to() + " (aylar dönemle kesilir)").blank();
        s.header(prepend(new String[]{"Kurs", "Ay"}, FUNNEL_COLUMNS)).freeze();
        for (CourseRow c : ov.courses()) {
            FunnelResponse one = funnel.funnel(providerId, period.from(), period.to(), new StatsFilter(null, null, c.courseId()), Granularity.MONTH);
            for (FunnelResponse.SeriesPoint p : one.series()) {
                s.row(prepend(new Object[]{c.name(), p.bucketStart().toString().substring(0, 7)}, funnelCells(p.numbers())));
            }
        }
        for (FunnelResponse.SeriesPoint p : fu.series()) {
            s.row(prepend(new Object[]{"Toplam", p.bucketStart().toString().substring(0, 7)}, funnelCells(p.numbers())));
        }
        s.finish();
    }

    private void applicationsSheet(XSSFWorkbook book, XlsxStyles styles, ApplicationStatsResponse ap) {
        XlsxSheet s = new XlsxSheet(book, "Başvuru özeti", styles);
        List<ApplicationStatus> statuses = new ArrayList<>(List.of(ApplicationStatus.values()));
        statuses.remove(ApplicationStatus.COURSE_DELETED);
        List<String> head = new ArrayList<>(List.of("Kurs", "Başvuru (dönemde)"));
        statuses.forEach(st -> head.add(ExportLabels.status(st)));
        head.addAll(List.of("Hiç kabul edilen", "Reddedilen", "Kabul oranı", "Aktif öğrenci", "Kontenjan", "Ayrılan (dönemde)", "Çıkarılan (dönemde)"));
        s.header(head.toArray(String[]::new)).freeze();
        for (ApplicationStatsResponse.CourseRow c : ap.courses()) {
            s.row(summaryRow(c.name(), c.summary(), statuses, c.activeStudents(), c.capacity(), c.left(), c.removed()));
        }
        s.row(summaryRow("Toplam", ap.total(), statuses, null, null, null, null));

        s.blank().title("Red nedenleri (tüm kurslar)").header("Neden", "Sayı");
        ap.total().rejectionReasons().forEach((reason, n) -> s.row(ExportLabels.rejectionReason(reason), n));

        ApplicationStatsResponse.ResponseTime rt = ap.responseTime();
        s.blank().title("Yanıt süresi").header("Ölçü", "Değer")
                .row("Yanıtlanan başvuru", rt.answered()).row("Yanıt bekleyen başvuru", rt.awaitingFirstResponse())
                .row("Ortalama ilk yanıt süresi (saat)", rt.averageHours())
                .row("Sohbet: yeni konuşma", rt.chatConversations()).row("Sohbet: yanıtlanan", rt.chatReplied())
                .row("Sohbet: ortalama ilk yanıt süresi (saat)", rt.chatAverageFirstReplyHours());
        if (ap.tryout() != null) {
            ApplicationStatsResponse.Tryout t = ap.tryout();
            s.blank().title("Deneme (yalnızca spor)").header("Ölçü", "Sayı")
                    .row("Davet edilen", t.invited()).row("Şu an bekleyen", t.waitingNow()).row("Katılmayan", t.didNotAttend())
                    .row("Denemeden sonra kabul", t.acceptedAfterTryout()).row("Denemeden sonra red", t.rejectedAfterTryout());
        }
        s.finish();
    }

    private static Object[] summaryRow(String name, ApplicationStatsResponse.Summary sum, List<ApplicationStatus> statuses, Long active, Integer capacity,
                                       Long left, Long removed) {
        List<Object> cells = new ArrayList<>();
        cells.add(name);
        cells.add(sum.applications());
        statuses.forEach(st -> cells.add(sum.byStatus().get(st.name())));
        cells.add(sum.acceptedEver());
        cells.add(sum.rejected());
        cells.add(sum.acceptanceRate());
        cells.add(active);
        cells.add(capacity);
        cells.add(left);
        cells.add(removed);
        return cells.toArray();
    }

    private void retentionSheet(XSSFWorkbook book, XlsxStyles styles, ApplicationStatsResponse ap) {
        XlsxSheet s = new XlsxSheet(book, "Ayrılma - aylık", styles);
        s.header("Ay", "Ayrılan", "Çıkarılan").freeze();
        ap.retention().forEach(m -> s.row(m.month(), m.left(), m.removed()));
        s.finish();
    }

    private void whoSheet(XSSFWorkbook book, XlsxStyles styles, WhoAppliesResponse who) {
        XlsxSheet s = new XlsxSheet(book, "Kimler başvuruyor", styles);
        s.title("5'ten az kişilik gruplar gizlenir (\"" + ExportLabels.HIDDEN + "\"), küçük aralıklar birleştirilir.").blank();
        if (who.ageDistribution() != null) {
            s.title("Yaş dağılımı").header("Aralık", "Başvuru");
            who.ageDistribution().buckets().forEach(b -> s.row(range(b, " yaş"), count(b.count(), b.suppressed())));
            s.row("Toplam", count(who.ageDistribution().total()));
            s.blank();
        }
        if (who.gradeDistribution() != null) {
            s.title("Sınıf dağılımı (Eğitim)").header("Aralık", "Başvuru");
            who.gradeDistribution().buckets().forEach(b -> s.row(range(b, ". sınıf"), count(b.count(), b.suppressed())));
            s.row("Toplam", count(who.gradeDistribution().total()));
            s.blank();
        }
        if (who.genderSplit() != null) {
            s.title("Cinsiyet (spor)").header("Grup", "Başvuru")
                    .row("Erkek", count(who.genderSplit().male())).row("Kadın", count(who.genderSplit().female()))
                    .row("Toplam", count(who.genderSplit().total()));
            s.blank();
        }
        if (who.supportNeeds() != null) {
            s.title("Destek ihtiyacı (yalnızca sayı)").header("Grup", "Başvuru")
                    .row("Destek ihtiyacı olduğunu belirten", count(who.supportNeeds().withSupportNeeds()))
                    .row("Başvuran", count(who.supportNeeds().applicants()));
        }
        s.finish();
    }

    private static String range(PrivateBucket b, String unit) {
        String r = b.to() == null ? b.from() + "+" : b.from() == b.to() ? String.valueOf(b.from()) : b.from() + "-" + b.to();
        return r + unit;
    }

    /** A count, or "&lt;5" when it is hidden by the minimum group size. */
    static Object count(PrivateCount c) {
        return c == null ? null : count(c.count(), c.suppressed());
    }

    static Object count(Long n, boolean suppressed) {
        return suppressed || n == null ? ExportLabels.HIDDEN : n;
    }
}
