package com.kursbul.api.service.export.impl;

import com.kursbul.api.dto.export.ExportFile;
import com.kursbul.api.dto.stats.ApplicationStatsResponse;
import com.kursbul.api.dto.stats.DemandResponse;
import com.kursbul.api.dto.stats.FunnelResponse;
import com.kursbul.api.dto.stats.FunnelResponse.Numbers;
import com.kursbul.api.dto.stats.PrivateCount;
import com.kursbul.api.dto.stats.StatsFilter;
import com.kursbul.api.dto.stats.StatsPeriod;
import com.kursbul.api.entity.application.enums.ApplicationStatus;
import com.kursbul.api.entity.provider.ProviderEntity;
import com.kursbul.api.security.Caller;
import com.kursbul.api.service.activitylog.ActivityLogService;
import com.kursbul.api.service.export.SummaryReportService;
import com.kursbul.api.service.export.support.ExportLimiter;
import com.kursbul.api.service.provider.support.ProviderAccess;
import com.kursbul.api.service.stats.ApplicationStatsService;
import com.kursbul.api.service.stats.DemandStatsService;
import com.kursbul.api.service.stats.FunnelStatsService;
import com.kursbul.api.service.stats.FunnelStatsService.Granularity;
import com.kursbul.api.service.stats.support.StatsEntitlements;
import com.kursbul.api.service.stats.support.StatsEntitlements.StatsFeature;
import com.kursbul.api.util.activitylog.ActivityActions;
import com.kursbul.api.util.export.ExportLabels;
import com.kursbul.api.util.export.ExportNames;
import com.kursbul.api.util.export.ExportSupport;
import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.util.UUID;
import org.openpdf.text.Document;
import org.openpdf.text.DocumentException;
import org.openpdf.text.Element;
import org.openpdf.text.Font;
import org.openpdf.text.PageSize;
import org.openpdf.text.Paragraph;
import org.openpdf.text.Phrase;
import org.openpdf.text.Rectangle;
import org.openpdf.text.pdf.BaseFont;
import org.openpdf.text.pdf.PdfContentByte;
import org.openpdf.text.pdf.PdfPCell;
import org.openpdf.text.pdf.PdfPCellEvent;
import org.openpdf.text.pdf.PdfPTable;
import org.openpdf.text.pdf.PdfWriter;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The summary report as a PDF (doc 10 section 2, doc 24): title page, funnel, applications and acceptance, rejection
 * reasons, retention, demand highlights and price context, as plain tables (the funnel has simple bars). It is built only
 * from the aggregate stats responses; it never receives an applicant, a guardian or an account, so it holds no personal
 * data and can be shared with a board, a sponsor or a municipality (and, later, be emailed).
 * <p>Text is set in the built-in Helvetica with the Cp1254 (Turkish) encoding, so the Turkish letters need no font file.
 */
@Service
public class SummaryReportServiceImpl implements SummaryReportService {

    private static final Color COBALT = new Color(0x00, 0x47, 0xAB);
    private static final Color LIGHT = new Color(0xE8, 0xEE, 0xF8);
    private static final StatsFilter ALL_COURSES = new StatsFilter(null, null, null);
    /** The PDF font encoding: Windows-1254 is the Turkish code page (ş ğ ı İ ç ö ü). */
    static final String ENCODING = "Cp1254";

    private final FunnelStatsService funnel;
    private final ApplicationStatsService applications;
    private final DemandStatsService demand;
    private final StatsEntitlements entitlements;
    private final ProviderAccess access;
    private final ActivityLogService activity;
    private final ExportLimiter limiter;
    private final Clock clock;

    public SummaryReportServiceImpl(FunnelStatsService funnel, ApplicationStatsService applications, DemandStatsService demand,
                                    StatsEntitlements entitlements, ProviderAccess access, ActivityLogService activity, ExportLimiter limiter,
                                    Clock clock) {
        this.funnel = funnel;
        this.applications = applications;
        this.demand = demand;
        this.entitlements = entitlements;
        this.access = access;
        this.activity = activity;
        this.limiter = limiter;
        this.clock = clock;
    }

    @Override
    @Transactional
    public ExportFile summary(UUID providerId, LocalDate from, LocalDate to) {
        ProviderEntity provider = access.load(providerId);
        entitlements.requireStats(providerId, StatsFeature.REPORT_PDF);
        StatsPeriod period = StatsPeriod.resolve(from, to, clock);
        limiter.check();

        byte[] bytes = render(provider, period);
        activity.record(Caller.accountId(), access.actorRole(providerId), providerId, null, ActivityActions.EXPORT_SUMMARY,
                ActivityActions.TARGET_PROVIDER, providerId, ExportSupport.periodDetails(period));
        return new ExportFile(bytes, ExportNames.summary(period.from(), period.to()), ExportFile.PDF);
    }

    /**
     * The same PDF for the monthly email job (doc 24): no caller, no rate limit and no export log entry (the job writes its
     * own). Passes the same plan gating point as a download. The period is chosen by the job (a whole calendar month).
     */
    @Override
    @Transactional(readOnly = true)
    public ExportFile summaryForJob(UUID providerId, StatsPeriod period) {
        ProviderEntity provider = access.load(providerId);
        entitlements.requireStats(providerId, StatsFeature.REPORT_PDF);
        return new ExportFile(render(provider, period), ExportNames.summary(period.from(), period.to()), ExportFile.PDF);
    }

    private byte[] render(ProviderEntity provider, StatsPeriod period) {
        UUID providerId = provider.getId();
        FunnelResponse fu = funnel.funnel(providerId, period.from(), period.to(), ALL_COURSES, Granularity.MONTH);
        ApplicationStatsResponse ap = applications.applications(providerId, period.from(), period.to(), ALL_COURSES);
        DemandResponse de = demand.demand(providerId, period.from(), period.to());
        LocalDate today = com.kursbul.api.util.StatsDays.today(clock);
        return new Report(provider.getName(), period, today).build(fu, ap, de);
    }

    /** One PDF being written. */
    private static final class Report {

        private final String providerName;
        private final StatsPeriod period;
        private final LocalDate today;
        private Font base;
        private Font bold;
        private Font small;
        private Font white;
        private Font h1;
        private Font h2;

        Report(String providerName, StatsPeriod period, LocalDate today) {
            this.providerName = providerName;
            this.period = period;
            this.today = today;
        }

        byte[] build(FunnelResponse fu, ApplicationStatsResponse ap, DemandResponse de) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            Document doc = new Document(PageSize.A4, 40, 40, 50, 50);
            try {
                PdfWriter.getInstance(doc, out);
                doc.addTitle("Kursbul özet rapor");
                doc.addCreator("Kursbul");
                BaseFont regular = BaseFont.createFont(BaseFont.HELVETICA, ENCODING, BaseFont.NOT_EMBEDDED);
                BaseFont boldFace = BaseFont.createFont(BaseFont.HELVETICA_BOLD, ENCODING, BaseFont.NOT_EMBEDDED);
                base = new Font(regular, 9.5f);
                bold = new Font(boldFace, 9.5f);
                small = new Font(regular, 8f, Font.NORMAL, Color.DARK_GRAY);
                white = new Font(boldFace, 9f, Font.NORMAL, Color.WHITE);
                h1 = new Font(boldFace, 26f, Font.NORMAL, COBALT);
                h2 = new Font(boldFace, 14f, Font.NORMAL, COBALT);
                doc.open();

                titlePage(doc);
                doc.newPage();
                funnelSection(doc, fu);
                applicationsSection(doc, ap);
                rejectionSection(doc, ap);
                retentionSection(doc, ap);
                demandSection(doc, de);
                priceSection(doc, de);
                doc.add(spaced(new Paragraph("5'ten az kişilik gruplar \"" + ExportLabels.HIDDEN + "\" olarak gösterilir. Bu rapor kişisel veri içermez.", small), 14));
                doc.close();
            } catch (DocumentException | IOException e) {
                throw new IllegalStateException("The summary report could not be written", e);
            }
            return out.toByteArray();
        }

        private void titlePage(Document doc) throws DocumentException {
            doc.add(spaced(new Paragraph("Kursbul", new Font(base.getBaseFont(), 12f, Font.NORMAL, COBALT)), 120));
            doc.add(spaced(new Paragraph("Özet Rapor", h1), 6));
            doc.add(spaced(new Paragraph(providerName, new Font(bold.getBaseFont(), 18f)), 14));
            doc.add(new Paragraph("Dönem: " + date(period.from()) + " - " + date(period.to()), new Font(base.getBaseFont(), 12f)));
            doc.add(spaced(new Paragraph("Hazırlanma tarihi: " + date(today), base), 4));
            doc.add(spaced(new Paragraph("Bu rapor yalnızca toplu sayılar içerir; hiçbir kişinin adı, iletişim bilgisi veya sağlık bilgisi yer almaz.", small), 40));
        }

        private void funnelSection(Document doc, FunnelResponse fu) throws DocumentException {
            doc.add(heading("Görünürlük hunisi"));
            PdfPTable t = table(new float[]{3.2f, 1.4f, 1.4f, 1.2f, 3.4f});
            head(t, "Adım", "Bu dönem", "Önceki dönem", "Oran", "");
            Numbers cur = fu.total();
            Numbers prev = fu.previousTotal();
            long max = Math.max(1, cur.impressions());
            funnelRow(t, "Aramada görüldü", cur.impressions(), prev.impressions(), null, max);
            funnelRow(t, "Sayfa açıldı", cur.pageViews(), prev.pageViews(), cur.rates().viewRate(), max);
            funnelRow(t, "İletişim dokunuşu", cur.contactTaps(), prev.contactTaps(), cur.rates().contactRate(), max);
            funnelRow(t, "Başvuru başlatıldı", cur.applyStarts(), prev.applyStarts(), cur.rates().applyStartRate(), max);
            funnelRow(t, "Başvuru gönderildi", cur.applications(), prev.applications(), cur.rates().applicationRate(), max);
            doc.add(t);
            doc.add(spaced(new Paragraph("Oranlar sayfa açılışlarına göredir (ilk satır hariç).", small), 4));
        }

        private void funnelRow(PdfPTable t, String step, long cur, long prev, BigDecimal rate, long max) {
            t.addCell(cell(step, base, Element.ALIGN_LEFT));
            t.addCell(cell(String.valueOf(cur), base, Element.ALIGN_RIGHT));
            t.addCell(cell(String.valueOf(prev), base, Element.ALIGN_RIGHT));
            t.addCell(cell(percent(rate), base, Element.ALIGN_RIGHT));
            PdfPCell bar = cell("", base, Element.ALIGN_LEFT);
            double share = Math.min(1.0, (double) cur / max);
            bar.setCellEvent(new Bar(share));
            t.addCell(bar);
        }

        private void applicationsSection(Document doc, ApplicationStatsResponse ap) throws DocumentException {
            doc.add(heading("Başvurular ve kabul"));
            ApplicationStatsResponse.Summary s = ap.total();
            PdfPTable t = table(new float[]{4f, 1.5f});
            head(t, "Durum (dönemde gelen başvurular)", "Sayı");
            row(t, "Başvuru", String.valueOf(s.applications()));
            for (ApplicationStatus st : ApplicationStatus.values()) {
                if (st != ApplicationStatus.COURSE_DELETED) {
                    row(t, ExportLabels.status(st), String.valueOf(s.byStatus().getOrDefault(st.name(), 0L)));
                }
            }
            row(t, "Hiç kabul edilen", String.valueOf(s.acceptedEver()));
            row(t, "Kabul oranı", percent(s.acceptanceRate()));
            ApplicationStatsResponse.ResponseTime rt = ap.responseTime();
            row(t, "Ortalama ilk yanıt süresi (saat)", rt.averageHours() == null ? "-" : rt.averageHours().toPlainString());
            doc.add(t);

            doc.add(spaced(new Paragraph("Kurslara göre", bold), 8));
            PdfPTable c = table(new float[]{4f, 1.3f, 1.3f, 1.3f, 1.8f});
            head(c, "Kurs", "Başvuru", "Kabul", "Red", "Aktif / kontenjan");
            for (ApplicationStatsResponse.CourseRow r : ap.courses()) {
                c.addCell(cell(r.name(), base, Element.ALIGN_LEFT));
                c.addCell(cell(String.valueOf(r.summary().applications()), base, Element.ALIGN_RIGHT));
                c.addCell(cell(String.valueOf(r.summary().acceptedEver()), base, Element.ALIGN_RIGHT));
                c.addCell(cell(String.valueOf(r.summary().rejected()), base, Element.ALIGN_RIGHT));
                c.addCell(cell(r.activeStudents() + " / " + (r.capacity() == null ? "-" : r.capacity()), base, Element.ALIGN_RIGHT));
            }
            doc.add(c);
        }

        private void rejectionSection(Document doc, ApplicationStatsResponse ap) throws DocumentException {
            doc.add(heading("Red nedenleri"));
            PdfPTable t = table(new float[]{4f, 1.5f});
            head(t, "Neden", "Sayı");
            ap.total().rejectionReasons().forEach((reason, n) -> row(t, ExportLabels.rejectionReason(reason), String.valueOf(n)));
            doc.add(t);
        }

        private void retentionSection(Document doc, ApplicationStatsResponse ap) throws DocumentException {
            doc.add(heading("Öğrenci devamı"));
            PdfPTable t = table(new float[]{2f, 1.5f, 1.5f});
            head(t, "Ay", "Ayrılan", "Çıkarılan");
            ap.retention().forEach(m -> row(t, m.month(), String.valueOf(m.left()), String.valueOf(m.removed())));
            doc.add(t);
        }

        private void demandSection(Document doc, DemandResponse de) throws DocumentException {
            doc.add(heading("Talep öne çıkanlar"));
            doc.add(new Paragraph("Bölgenizde ailelerin yaptığı aramalar (kişisel veri içermez).", small));
            PdfPTable top = table(new float[]{4f, 1.5f});
            head(top, "En çok aranan branşlar", "Arama");
            de.topBranches().stream().limit(5).forEach(b -> row(top, b.name(), count(b.searches())));
            doc.add(spaced(top, 4));

            PdfPTable unmet = table(new float[]{3f, 2.4f, 1.2f, 1.4f});
            head(unmet, "Karşılanmayan talep: branş", "İlçe", "Arama", "Sonuçsuz");
            de.unmetDemand().stream().limit(5).forEach(u -> {
                unmet.addCell(cell(u.branchName(), base, Element.ALIGN_LEFT));
                unmet.addCell(cell(u.districtName(), base, Element.ALIGN_LEFT));
                unmet.addCell(cell(count(u.searches()), base, Element.ALIGN_RIGHT));
                unmet.addCell(cell(count(u.zeroResultSearches()), base, Element.ALIGN_RIGHT));
            });
            doc.add(spaced(unmet, 8));

            PdfPTable days = table(new float[]{4f, 1.5f});
            head(days, "Gün", "Arama");
            de.peakDays().forEach(d -> row(days, ExportLabels.dayOfWeek(d.dayOfWeek()), count(d.searches())));
            doc.add(spaced(days, 8));
            doc.add(new Paragraph("Erişilebilirlik filtresi kullanılan arama: " + count(de.accessibility().searchesWithDisabilityFilter()), base));
        }

        private void priceSection(Document doc, DemandResponse de) throws DocumentException {
            doc.add(heading("Fiyat karşılaştırması"));
            PdfPTable t = table(new float[]{3.2f, 2.2f, 1.5f, 1.8f, 1.3f});
            head(t, "Kurs", "İlçe / branş", "Aylık ücret", "Bölge ortalaması", "Kurs sayısı");
            for (DemandResponse.PriceContext p : de.priceContext()) {
                t.addCell(cell(p.courseName(), base, Element.ALIGN_LEFT));
                t.addCell(cell(p.districtName() + " / " + p.branchName(), base, Element.ALIGN_LEFT));
                t.addCell(cell(money(p.monthlyPrice()), base, Element.ALIGN_RIGHT));
                t.addCell(cell(p.hidden() ? "yetersiz veri" : money(p.averageMonthlyPrice()), base, Element.ALIGN_RIGHT));
                t.addCell(cell(p.hidden() || p.comparableCourses() == null ? "-" : String.valueOf(p.comparableCourses()), base, Element.ALIGN_RIGHT));
            }
            doc.add(t);
            doc.add(spaced(new Paragraph("Ortalama, aynı branşta ve ilçedeki diğer kurumların kurslarından hesaplanır; en az 5 kurs yoksa gösterilmez.", small), 4));
        }

        // ------------------------------------------------------------ small helpers

        private Paragraph heading(String text) {
            Paragraph p = new Paragraph(text, h2);
            p.setSpacingBefore(16f);
            p.setSpacingAfter(6f);
            return p;
        }

        private static Paragraph spaced(Paragraph p, float before) {
            p.setSpacingBefore(before);
            return p;
        }

        private static PdfPTable spaced(PdfPTable t, float before) {
            t.setSpacingBefore(before);
            return t;
        }

        private static PdfPTable table(float[] widths) throws DocumentException {
            PdfPTable t = new PdfPTable(widths);
            t.setWidthPercentage(100);
            return t;
        }

        private void head(PdfPTable t, String... names) {
            for (String n : names) {
                PdfPCell c = new PdfPCell(new Phrase(n, white));
                c.setBackgroundColor(COBALT);
                c.setPadding(4f);
                c.setBorderColor(COBALT);
                t.addCell(c);
            }
        }

        private void row(PdfPTable t, String label, String... values) {
            t.addCell(cell(label, base, Element.ALIGN_LEFT));
            for (String v : values) {
                t.addCell(cell(v, base, Element.ALIGN_RIGHT));
            }
        }

        private PdfPCell cell(String text, Font font, int align) {
            PdfPCell c = new PdfPCell(new Phrase(text == null ? "" : text, font));
            c.setHorizontalAlignment(align);
            c.setPadding(4f);
            c.setBorderColor(Color.LIGHT_GRAY);
            return c;
        }

        private static String count(PrivateCount c) {
            return c == null || c.suppressed() || c.count() == null ? ExportLabels.HIDDEN : String.valueOf(c.count());
        }

        private static String percent(BigDecimal fraction) {
            return fraction == null ? "-" : fraction.multiply(BigDecimal.valueOf(100)).setScale(1, RoundingMode.HALF_UP).toPlainString() + " %";
        }

        private static String money(BigDecimal amount) {
            return amount == null ? "-" : amount.setScale(0, RoundingMode.HALF_UP).toPlainString() + " TL";
        }

        private static String date(LocalDate d) {
            return String.format("%02d.%02d.%d", d.getDayOfMonth(), d.getMonthValue(), d.getYear());
        }
    }

    /** Draws a bar in a table cell: a light-blue frame and a cobalt fill as wide as {@code share} of the cell. */
    private record Bar(double share) implements PdfPCellEvent {

        @Override
        public void cellLayout(PdfPCell cell, Rectangle r, PdfContentByte[] canvases) {
            PdfContentByte cb = canvases[PdfPTable.BACKGROUNDCANVAS];
            float w = r.getWidth() - 8f;
            float y = r.getBottom() + (r.getHeight() - 8f) / 2f;
            cb.saveState();
            cb.setColorFill(LIGHT);
            cb.rectangle(r.getLeft() + 4f, y, w, 8f);
            cb.fill();
            cb.setColorFill(COBALT);
            cb.rectangle(r.getLeft() + 4f, y, (float) (w * share), 8f);
            cb.fill();
            cb.restoreState();
        }
    }
}
