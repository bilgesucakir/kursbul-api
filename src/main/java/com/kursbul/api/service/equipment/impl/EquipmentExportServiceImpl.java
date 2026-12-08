package com.kursbul.api.service.equipment.impl;

import com.kursbul.api.dto.export.ExportFile;
import com.kursbul.api.entity.equipment.EquipmentItemEntity;
import com.kursbul.api.entity.equipment.EquipmentLoanEntity;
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
import com.kursbul.api.util.export.XlsxSheet;
import com.kursbul.api.util.export.XlsxStyles;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Clock;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The equipment Excel (doc 34, doc 24 style): sheet "Öğrencilerde" (who holds what, the pieces still out), sheet "Stok" (every type with total, out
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
        access.load(providerId);
        entitlements.requireStats(providerId, StatsFeature.EXPORTS);
        limiter.check();
        if (loans.countOpenOfProvider(providerId) > EquipmentRules.MAX_EXPORT_ROWS) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "EXPORT_TOO_LARGE", "Too many rows for one file.");
        }
        LocalDate today = StatsDays.today(clock);
        List<EquipmentLoanEntity> open = loans.findAllOpenOfProvider(providerId, PageRequest.of(0, EquipmentRules.MAX_EXPORT_ROWS));
        List<Object[]> stock = items.allWithOut(providerId);
        open = open.stream().sorted(java.util.Comparator.comparing((EquipmentLoanEntity l) -> l.getItem().getNameKey())
                .thenComparing(EquipmentLoanEntity::getStudent, AttendanceRules.BY_NAME).thenComparing(EquipmentLoanEntity::getGivenOn)
                .thenComparing(EquipmentLoanEntity::getId)).toList();

        try (XSSFWorkbook book = new XSSFWorkbook()) {
            XlsxStyles styles = XlsxStyles.of(book);
            XlsxSheet held = new XlsxSheet(book, "Öğrencilerde", styles);
            held.header("Malzeme tipi", "Öğrenci", "Adet", "Veriliş tarihi", "Beklenen iade tarihi", "Gecikti", "Not").freeze();
            for (EquipmentLoanEntity l : open) {
                boolean overdue = l.getExpectedBackOn() != null && l.getExpectedBackOn().isBefore(today);
                held.row(l.getItem().getName(), AttendanceRules.fullName(l.getStudent()), l.outstanding(), l.getGivenOn(), l.getExpectedBackOn(), overdue,
                        l.getNote());
            }
            held.finish();

            XlsxSheet list = new XlsxSheet(book, "Stok", styles);
            list.header("Malzeme tipi", "Toplam", "Öğrencilerde", "Depoda", "Not").freeze();
            for (Object[] row : stock) {
                EquipmentItemEntity i = (EquipmentItemEntity) row[0];
                long out = ((Number) row[1]).longValue();
                list.row(i.getName(), i.getTotalQuantity(), out, i.getTotalQuantity() - out, i.getNote());
            }
            list.finish();

            XlsxSheet info = new XlsxSheet(book, "Bilgi", styles);
            info.title("Kişisel veri uyarısı").row("Bu dosya kişisel veri içerir, çocuklara ait veriler de dahil.")
                    .row("Dosyayı indirdiğiniz andan itibaren KVKK kapsamında veri sorumlusu sizsiniz.")
                    .row("Dosyayı yalnızca kursun işleyişi için kullanın, yetkisiz kişilerle paylaşmayın ve işiniz bitince silin.")
                    .blank().title("Dosya")
                    .row("Oluşturulma tarihi", today)
                    .row("Malzeme tipi sayısı", stock.size())
                    .row("Öğrencilerdeki açık kayıt sayısı", open.size())
                    .row("Bu dosya kurumun tuttuğu kayıtların dökümüdür; resmi bir belge değildir.");
            info.finish();

            ByteArrayOutputStream out = new ByteArrayOutputStream();
            book.write(out);

            // Counts only: nothing of what is in the file (doc 11).
            Map<String, Object> details = new LinkedHashMap<>();
            details.put("openLoans", open.size());
            details.put("items", stock.size());
            activity.record(Caller.accountId(), access.actorRole(providerId), providerId, null, ActivityActions.EXPORT_EQUIPMENT,
                    ActivityActions.TARGET_PROVIDER, providerId, details);
            return new ExportFile(out.toByteArray(), ExportNames.equipment(today), ExportFile.XLSX);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
