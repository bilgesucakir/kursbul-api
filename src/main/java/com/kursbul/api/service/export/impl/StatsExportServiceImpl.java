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
import com.kursbul.api.entity.provider.ProviderEntity;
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
import com.kursbul.api.util.StatsDays;
import com.kursbul.api.util.activitylog.ActivityActions;
import com.kursbul.api.util.dues.DuesRules;
import com.kursbul.api.util.export.ExportLabels;
import com.kursbul.api.util.export.ExportNames;
import com.kursbul.api.util.export.ExportSupport;
import com.kursbul.api.util.export.XlsxBook;
import com.kursbul.api.util.export.XlsxChart;
import com.kursbul.api.util.export.XlsxChart.Series;
import com.kursbul.api.util.export.XlsxSheet;
import com.kursbul.api.util.export.XlsxSheet.Styled;
import com.kursbul.api.util.export.XlsxStyles.Format;
import com.kursbul.api.util.export.XlsxStyles.Look;
import com.kursbul.api.util.export.XlsxSummary;
import com.kursbul.api.util.export.XlsxSummary.Card;
import com.kursbul.api.util.stats.StatsSupport;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The stats as an Excel file (doc 10 section 2, doc 24 sections 2 and 4a), in the words of the statistics page. It calls the same stats services as the JSON endpoints and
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
        ProviderEntity provider = access.load(providerId);
        entitlements.requireStats(providerId, StatsFeature.EXPORTS);
        StatsPeriod period = StatsPeriod.resolve(from, to, clock);
        limiter.check();

        OverviewResponse ov = overview.overview(providerId, period.from(), period.to(), ALL_COURSES);
        FunnelResponse fu = funnel.funnel(providerId, period.from(), period.to(), ALL_COURSES, Granularity.MONTH);
        ApplicationStatsResponse ap = applications.applications(providerId, period.from(), period.to(), ALL_COURSES);
        WhoAppliesResponse who = whoApplies.whoApplies(providerId, period.from(), period.to(), ALL_COURSES);

        ApplicationStatsResponse before = applications.applications(providerId, fu.previousPeriod().from(), fu.previousPeriod().to(), ALL_COURSES);

        try (XlsxBook book = new XlsxBook()) {
            XlsxSummary page = book.summary(28, 18, 18, 18, 22, 4, 14, 14, 14);
            page.banner("İstatistikler", provider.getName() + "  |  " + ExportSupport.range(period.from(), period.to()) + "  |  önceki dönem: "
                    + ExportSupport.range(fu.previousPeriod().from(), fu.previousPeriod().to()));
            summary(page, fu, ap, before);
            coursesSheet(book.sheet("Kurslar"), ov, fu, ap);
            monthsSheet(book.sheet("Aylar"), providerId, period, fu, ap);
            whoSheet(book.sheet("Kimler başvuruyor"), who);
            reasonsSheet(book.sheet("Red nedenleri"), ap);
            processSheet(book.sheet("Yanıt ve deneme"), ap);
            book.sheet("Bilgi").title("Dosya").row("Başlangıç tarihi", period.from()).row("Bitiş tarihi", period.to())
                    .row("Oluşturulma tarihi", StatsDays.today(clock))
                    .text("Bu dosyada kişi adı yoktur; yalnızca toplam sayılar vardır.")
                    .text("Öğrenci sayısı ve doluluk bugünkü durumdur; diğer sayılar seçilen döneme aittir.")
                    .text("Kabul oranı yalnızca sonuçlanan başvurulara bakar: kabul edilenler / (kabul edilenler + reddedilenler).")
                    .finish();
            byte[] bytes = book.bytes();
            activity.record(Caller.accountId(), access.actorRole(providerId), providerId, null, ActivityActions.EXPORT_STATS,
                    ActivityActions.TARGET_PROVIDER, providerId, periodDetails(period));
            return new ExportFile(bytes, ExportNames.stats(StatsDays.today(clock)), ExportFile.XLSX);
        }
    }

    // ---------------------------------------------------------------- sheets

    private static final String SEEN = "Aramada görüldü";
    private static final String OPENED = "Sayfası açıldı";

    private static void summary(XlsxSummary page, FunnelResponse fu, ApplicationStatsResponse ap, ApplicationStatsResponse before) {
        // Occupancy: only the courses that have a capacity.
        List<ApplicationStatsResponse.CourseRow> limited = ap.courses().stream().filter(c -> c.capacity() != null).toList();
        BigDecimal occupancy = StatsSupport.rate(limited.stream().mapToLong(ApplicationStatsResponse.CourseRow::activeStudents).sum(),
                limited.stream().mapToLong(ApplicationStatsResponse.CourseRow::capacity).sum());
        String[] names = {SEEN, OPENED, "Başvurdu", "Kabul edildi"};
        long[] now = {fu.total().impressions(), fu.total().pageViews(), ap.total().applications(), ap.total().acceptedEver()};
        long[] then = {fu.previousTotal().impressions(), fu.previousTotal().pageViews(), before.total().applications(), before.total().acceptedEver()};
        page.cards(new Card(SEEN, now[0], Format.INT), new Card(OPENED, now[1], Format.INT), new Card("Başvuru", now[2], Format.INT),
                new Card("Kabul edildi", now[3], Format.INT), new Card("Doluluk", occupancy == null ? "–" : occupancy, Format.PERCENT));
        List<Object[]> steps = new ArrayList<>();
        for (int i = 0; i < names.length; i++) {
            BigDecimal change = then[i] == 0 ? null : StatsSupport.rate(now[i], then[i]).subtract(BigDecimal.ONE);
            Look look = change == null || change.signum() == 0 ? null : change.signum() > 0 ? Look.GREEN : Look.RED;
            steps.add(new Object[]{names[i], now[i], then[i], change == null ? null : new Styled(change, Format.CHANGE, look), i == 0 ? null : StatsSupport.rate(now[i], now[i - 1])});
        }
        page.table("Görünmeden kabule", List.of("Adım", "Bu dönem", "Önceki dönem", "Değişim", "Bir önceki adımdan geçen"),
                List.of(Format.INT, Format.INT, Format.CHANGE, Format.PERCENT), steps, null);
        if (ap.courses().isEmpty()) {
            page.note("Bu dönemde yayında kurs yok.");
            return;
        }
        Map<UUID, Numbers> visits = visits(fu);
        boolean all = ap.courses().size() <= XlsxSummary.CHART_ROWS;
        List<ApplicationStatsResponse.CourseRow> shown = all ? ap.courses() : ap.courses().stream()
                .sorted(Comparator.comparingLong((ApplicationStatsResponse.CourseRow c) -> c.summary().applications()).reversed()).limit(XlsxSummary.CHART_ROWS).toList();
        int top = page.tableTop();
        int last = top + shown.size() - 1;
        page.table(all ? "Kurslara göre" : "En çok başvuru alan " + shown.size() + " kurs", List.of("Kurs", OPENED, "Başvuru", "Kabul edildi", "Doluluk"),
                List.of(Format.INT, Format.INT, Format.INT, Format.PERCENT), shown.stream().map(c -> new Object[]{c.name(),
                        visits.containsKey(c.courseId()) ? visits.get(c.courseId()).pageViews() : null, c.summary().applications(), c.summary().acceptedEver(), occupancy(c)}).toList(), null);
        page.bars(top, last, 4);
        page.chart(new XlsxChart("Kurslara göre başvuru ve kabul", true, false, false, top, last,
                List.of(new Series("Başvuru", 2, XlsxChart.BLUE), new Series("Kabul edildi", 3, XlsxChart.GREEN)),
                shown.stream().mapToLong(c -> c.summary().applications()).max().orElse(0)), 0, page.next(), 5, page.next() + 18);
    }

    private static Map<UUID, Numbers> visits(FunnelResponse fu) {
        Map<UUID, Numbers> visits = new HashMap<>();
        fu.courses().forEach(c -> visits.put(c.courseId(), c.current()));
        return visits;
    }

    private static BigDecimal occupancy(ApplicationStatsResponse.CourseRow c) {
        return c.capacity() == null ? null : StatsSupport.rate(c.activeStudents(), c.capacity());
    }

    private static void coursesSheet(XlsxSheet s, OverviewResponse ov, FunnelResponse fu, ApplicationStatsResponse ap) {
        s.list("Kurs", "Tür", "Durum", "Kontenjan", "Öğrenci", "Doluluk", SEEN, OPENED, "İletişime dokundu", "Başvuruya başladı", "Başvuru", "Başvuru oranı",
                "Kabul edildi", "Reddedildi", "Kabul oranı", "Cevap bekleyen", "Ayrılan / çıkarılan", "Popülerlik sırası");
        Map<UUID, Numbers> visits = visits(fu);
        Map<UUID, ApplicationStatsResponse.CourseRow> results = new HashMap<>();
        ap.courses().forEach(c -> results.put(c.courseId(), c));
        long students = 0;
        for (CourseRow c : ov.courses()) {
            Numbers n = visits.get(c.courseId());
            ApplicationStatsResponse.CourseRow r = results.get(c.courseId());
            students += r == null ? 0 : r.activeStudents();
            s.row(c.name(), ExportLabels.courseType(c.type()), c.status().name().equals("PUBLISHED") ? "Yayında" : "Arşivde", c.capacity(),
                    r == null ? null : r.activeStudents(), r == null ? null : Styled.percent(occupancy(r)),
                    n == null ? null : n.impressions(), n == null ? null : n.pageViews(), n == null ? null : n.contactTaps(), n == null ? null : n.applyStarts(),
                    c.applications(), n == null ? null : Styled.percent(n.rates().applicationRate()),
                    r == null ? null : r.summary().acceptedEver(), r == null ? null : r.summary().rejected(), r == null ? null : Styled.percent(r.summary().acceptanceRate()),
                    waiting(c.submitted(), c.inReview(), c.waitingForTryout()), c.leftOrRemoved(), c.popularityRank());
        }
        s.bars(5).endList();
        OverviewResponse.Totals t = ov.totals();
        Numbers n = fu.total();
        s.totalRow("Toplam", null, null, t.capacity(), students, null, n.impressions(), n.pageViews(), n.contactTaps(), n.applyStarts(), t.applications(),
                Styled.percent(n.rates().applicationRate()), ap.total().acceptedEver(), ap.total().rejected(), Styled.percent(ap.total().acceptanceRate()),
                waiting(t.submitted(), t.inReview(), t.waitingForTryout()), t.leftOrRemoved(), null);
        s.wide(1, 2).finish();
    }

    private static long waiting(long submitted, long inReview, Long tryout) {
        return submitted + inReview + (tryout == null ? 0 : tryout);
    }

    /** One row per calendar month; the first and the last month are cut at the period. */
    private void monthsSheet(XlsxSheet s, UUID providerId, StatsPeriod period, FunnelResponse fu, ApplicationStatsResponse ap) {
        s.list("Ay", SEEN, OPENED, "Başvuru", "Kabul edildi", "Başvuru oranı", "Kabul oranı", "Ayrılan", "Çıkarılan");
        Map<String, ApplicationStatsResponse.RetentionMonth> left = new HashMap<>();
        ap.retention().forEach(m -> left.put(m.month(), m));
        long most = 0;
        for (FunnelResponse.SeriesPoint p : fu.series()) {
            LocalDate first = p.bucketStart().withDayOfMonth(1);
            LocalDate from = first.isBefore(period.from()) ? period.from() : first;
            LocalDate monthEnd = first.plusMonths(1).minusDays(1);
            ApplicationStatsResponse.Summary month = applications.applications(providerId, from, monthEnd.isAfter(period.to()) ? period.to() : monthEnd, ALL_COURSES).total();
            most = Math.max(most, month.applications());
            ApplicationStatsResponse.RetentionMonth gone = left.get(YearMonth.from(first).toString());
            s.row(DuesRules.monthName(first), p.numbers().impressions(), p.numbers().pageViews(), month.applications(), month.acceptedEver(),
                    Styled.percent(p.numbers().rates().applicationRate()), Styled.percent(month.acceptanceRate()), gone == null ? null : gone.left(), gone == null ? null : gone.removed());
        }
        s.chartBelow("Aylara göre başvuru ve kabul", 7, most, new Series("Başvuru", 3, XlsxChart.BLUE), new Series("Kabul edildi", 4, XlsxChart.GREEN));
        s.finish();
    }

    private static void reasonsSheet(XlsxSheet s, ApplicationStatsResponse ap) {
        s.list("Neden", "Başvuru", "Pay");
        long all = ap.total().rejectionReasons().values().stream().mapToLong(Long::longValue).sum();
        ap.total().rejectionReasons().entrySet().stream().sorted(Map.Entry.<String, Long>comparingByValue().reversed())
                .forEach(e -> s.row(ExportLabels.rejectionReason(e.getKey()), e.getValue(), Styled.percent(StatsSupport.rate(e.getValue(), all))));
        s.bars(2).finish();
    }

    private static void processSheet(XlsxSheet s, ApplicationStatsResponse ap) {
        ApplicationStatsResponse.ResponseTime rt = ap.responseTime();
        s.title("Yanıt süresi").header("Ölçü", "Değer")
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

    private static void whoSheet(XlsxSheet s, WhoAppliesResponse who) {
        s.note("Gizlilik için 5 kişiden küçük gruplar \"" + ExportLabels.HIDDEN + "\" yazılır, küçük aralıklar birleştirilir.").blank();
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
