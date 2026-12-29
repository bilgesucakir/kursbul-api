package com.kursbul.api.service.equipment.impl;

import com.kursbul.api.dto.export.ExportFile;
import com.kursbul.api.entity.equipment.EquipmentItemEntity;
import com.kursbul.api.entity.equipment.EquipmentLoanEntity;
import com.kursbul.api.entity.provider.ProviderEntity;
import com.kursbul.api.exception.ApiException;
import com.kursbul.api.repository.equipment.EquipmentItemRepository;
import com.kursbul.api.repository.equipment.EquipmentLoanRepository;
import com.kursbul.api.security.Caller;
import com.kursbul.api.service.activitylog.ActivityLogService;
import com.kursbul.api.service.equipment.EquipmentExportService;
import com.kursbul.api.service.export.support.ExportLimiter;
import com.kursbul.api.service.provider.support.ProviderAccess;
import com.kursbul.api.service.stats.support.StatsEntitlements;
import com.kursbul.api.service.stats.support.StatsEntitlements.StatsFeature;
import com.kursbul.api.util.StatsDays;
import com.kursbul.api.util.activitylog.ActivityActions;
import com.kursbul.api.util.attendance.AttendanceRules;
import com.kursbul.api.util.equipment.EquipmentRules;
import com.kursbul.api.util.export.ExportNames;
import com.kursbul.api.util.export.ExportSupport;
import com.kursbul.api.util.export.XlsxBook;
import com.kursbul.api.util.export.XlsxSheet;
import com.kursbul.api.util.export.XlsxSheet.Styled;
import com.kursbul.api.util.export.XlsxStyles.Format;
import com.kursbul.api.util.export.XlsxSummary;
import com.kursbul.api.util.export.XlsxSummary.Card;
import java.time.Clock;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The equipment Excel (doc 34, doc 24 sections 4a and 12): the page "Özet", sheet "Geciken iadeler", sheet "Öğrencilerde" (who holds what, the pieces still out), sheet "Stok" (every type with total, out
 * and available) and sheet "Bilgi" (the KVKK warning). Texts go through {@link XlsxSheet} (string cells, formula-injection guard).
 */
@Service
public class EquipmentExportServiceImpl implements EquipmentExportService {

    private final EquipmentItemRepository items;
    private final EquipmentLoanRepository loans;
    private final ProviderAccess access;
    private final ActivityLogService activity;
    private final ExportLimiter limiter;
    private final StatsEntitlements entitlements;
    private final Clock clock;

    public EquipmentExportServiceImpl(EquipmentItemRepository items, EquipmentLoanRepository loans, ProviderAccess access, ActivityLogService activity,
                                      ExportLimiter limiter, StatsEntitlements entitlements, Clock clock) {
        this.items = items;
        this.loans = loans;
        this.access = access;
        this.activity = activity;
        this.limiter = limiter;
        this.entitlements = entitlements;
        this.clock = clock;
    }

    @Override
    @Transactional
    public ExportFile export(UUID providerId, boolean acknowledged) {
        if (!acknowledged) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "KVKK_ACKNOWLEDGEMENT_REQUIRED",
                    "Confirm that you have read the KVKK warning (acknowledgeKvkk=true). The file contains personal data and you become its data controller.");
        }
        ProviderEntity provider = access.load(providerId);
        entitlements.requireStats(providerId, StatsFeature.EXPORTS);
        limiter.check();
        if (loans.countOpenOfProvider(providerId) > EquipmentRules.MAX_EXPORT_ROWS) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "EXPORT_TOO_LARGE", "Too many rows for one file.");
        }
        LocalDate today = StatsDays.today(clock);
        List<EquipmentLoanEntity> open = loans.findAllOpenOfProvider(providerId, PageRequest.of(0, EquipmentRules.MAX_EXPORT_ROWS));
        List<Object[]> stock = items.allWithOut(providerId);
        open = open.stream().sorted(Comparator.comparing((EquipmentLoanEntity l) -> l.getItem().getNameKey())
                .thenComparing(EquipmentLoanEntity::getStudent, AttendanceRules.BY_NAME).thenComparing(EquipmentLoanEntity::getGivenOn)
                .thenComparing(EquipmentLoanEntity::getId)).toList();

        try (XlsxBook book = new XlsxBook()) {
            workbook(book, provider.getName() + "  |  " + ExportSupport.day(today) + " itibarıyla", open, stock, today);
            book.info().row("Oluşturulma tarihi", today)
                    .row("Malzeme tipi sayısı", stock.size())
                    .row("Öğrencilerdeki açık kayıt sayısı", open.size())
                    .text("Bu dosya kurumun tuttuğu kayıtların dökümüdür; resmi bir belge değildir.")
                    .finish();
            byte[] bytes = book.tablesFirst().bytes();

            // Counts only: nothing of what is in the file (doc 11).
            Map<String, Object> details = new LinkedHashMap<>();
            details.put("openLoans", open.size());
            details.put("items", stock.size());
            activity.record(Caller.accountId(), access.actorRole(providerId), providerId, null, ActivityActions.EXPORT_EQUIPMENT,
                    ActivityActions.TARGET_PROVIDER, providerId, details);
            return new ExportFile(bytes, ExportNames.equipment(today), ExportFile.XLSX);
        }
    }

    private static void workbook(XlsxBook book, String subtitle, List<EquipmentLoanEntity> open, List<Object[]> stock, LocalDate today) {
        XlsxSummary page = book.summary(30, 18, 18, 18, 20, 4, 14, 14);
        summary(page.banner("Malzeme özeti", subtitle), stock, open.stream().filter(l -> overdue(l, today)).mapToLong(EquipmentLoanEntity::outstanding).sum());

        if (open.isEmpty()) { // nobody holds anything: the file opens on the stock, not on an empty list (owner, 2026-12-29)
            stock(book, stock);
        }
        XlsxSheet held = book.sheet("Kimde ne var"); // who holds what, first (owner, 2026-12-27)
        held.list("Malzeme tipi", "Öğrenci", "Adet", "Veriliş tarihi", "Beklenen iade tarihi", "Gecikti", "Not");
        for (EquipmentLoanEntity l : open) {
            held.row(l.getItem().getName(), AttendanceRules.fullName(l.getStudent()), l.outstanding(), l.getGivenOn(), l.getExpectedBackOn(),
                    Styled.of(overdue(l, today), Format.GENERAL).redIf(overdue(l, today)), l.getNote());
        }
        held.finish();
        if (!open.isEmpty()) {
            stock(book, stock);
        }

        XlsxSheet late = book.sheet("Geciken iadeler");
        late.list("Öğrenci", "Malzeme tipi", "Adet", "Veriliş tarihi", "Beklenen iade tarihi", "Gecikme (gün)");
        open.stream().filter(l -> overdue(l, today)).sorted(Comparator.comparing(EquipmentLoanEntity::getExpectedBackOn)) // the longest overdue first
                .forEach(l -> late.row(AttendanceRules.fullName(l.getStudent()), l.getItem().getName(), l.outstanding(), l.getGivenOn(), l.getExpectedBackOn(),
                        ChronoUnit.DAYS.between(l.getExpectedBackOn(), today)));
        late.finish();
    }

    /** Every material of the kurum with its numbers. */
    private static void stock(XlsxBook book, List<Object[]> stock) {
        XlsxSheet list = book.sheet("Stok");
        list.list("Malzeme tipi", "Toplam", "Öğrencilerde", "Depoda", "Not", "Kullanım oranı");
        for (Object[] row : stock) {
            EquipmentItemEntity i = (EquipmentItemEntity) row[0];
            long out = out(row);
            list.row(i.getName(), i.getTotalQuantity(), out, i.getTotalQuantity() - out, i.getNote(), Styled.of(share(out, i.getTotalQuantity()), Format.PERCENT));
        }
        list.finish();
    }

    private static void summary(XlsxSummary page, List<Object[]> stock, long late) {
        long total = stock.stream().mapToLong(EquipmentExportServiceImpl::total).sum();
        long out = stock.stream().mapToLong(EquipmentExportServiceImpl::out).sum();
        page.cards(new Card("Malzeme tipi", stock.size(), Format.INT), new Card("Toplam adet", total, Format.INT), new Card("Öğrencilerde", out, Format.INT),
                new Card("Depoda", total - out, Format.INT), new Card("Geciken adet", late, Format.INT));
        if (stock.isEmpty()) {
            page.note("Kayıtlı malzeme yok.");
            return;
        }
        boolean all = stock.size() <= XlsxSummary.CHART_ROWS;
        List<Object[]> shown = all ? stock : stock.stream().sorted(Comparator.comparingLong(EquipmentExportServiceImpl::out).reversed()).limit(XlsxSummary.CHART_ROWS).toList();
        page.table(all ? "Malzemelere göre" : "Öğrencilerde en çok olan " + shown.size() + " malzeme", List.of("Malzeme tipi", "Toplam", "Öğrencilerde", "Depoda", "Kullanım oranı"),
                List.of(Format.INT, Format.INT, Format.INT, Format.PERCENT), shown.stream().map(r -> new Object[]{((EquipmentItemEntity) r[0]).getName(), total(r), out(r),
                        total(r) - out(r), share(out(r), total(r))}).toList(), null);
        page.note((all ? "" : "Bütün malzemeler Stok sayfasında. ") + "Geciken iadelerin kimde olduğu Geciken iadeler sayfasında; en uzun geciken en üstte.");
    }

    private static boolean overdue(EquipmentLoanEntity l, LocalDate today) {
        return l.getExpectedBackOn() != null && l.getExpectedBackOn().isBefore(today);
    }

    private static long total(Object[] row) {
        return ((EquipmentItemEntity) row[0]).getTotalQuantity();
    }

    private static long out(Object[] row) {
        return ((Number) row[1]).longValue();
    }

    private static double share(long part, long whole) {
        return whole == 0 ? 0 : part / (double) whole;
    }
}
