package com.kursbul.api.service.equipment.impl;

import static com.kursbul.api.util.application.ApplicationSupport.bad;

import com.kursbul.api.dto.equipment.EquipmentCheckResponse;
import com.kursbul.api.dto.equipment.EquipmentCheckResponse.Status;
import com.kursbul.api.dto.equipment.EquipmentConfirmRequest;
import com.kursbul.api.dto.equipment.EquipmentConfirmResponse;
import com.kursbul.api.dto.export.ExportFile;
import com.kursbul.api.entity.equipment.EquipmentItemEntity;
import com.kursbul.api.entity.equipment.enums.AdjustmentReason;
import com.kursbul.api.entity.plan.enums.FeatureKey;
import com.kursbul.api.exception.ApiException;
import com.kursbul.api.repository.account.AccountRepository;
import com.kursbul.api.repository.equipment.EquipmentItemRepository;
import com.kursbul.api.security.Caller;
import com.kursbul.api.service.activitylog.ActivityLogService;
import com.kursbul.api.service.equipment.EquipmentImportService;
import com.kursbul.api.service.equipment.support.EquipmentStock;
import com.kursbul.api.service.equipment.support.EquipmentUploadLimiter;
import com.kursbul.api.service.membership.EntitlementService;
import com.kursbul.api.service.provider.support.ProviderAccess;
import com.kursbul.api.util.StatsDays;
import com.kursbul.api.util.activitylog.ActivityActions;
import com.kursbul.api.util.equipment.EquipmentFileReader;
import com.kursbul.api.util.equipment.EquipmentFileReader.RawRow;
import com.kursbul.api.util.equipment.EquipmentImportMessages;
import com.kursbul.api.util.equipment.EquipmentRules;
import com.kursbul.api.util.equipment.EquipmentTemplates;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

/**
 * The Malzeme upload (doc 34 section 5). The file is read in memory, checked and dropped: nothing of it is stored.
 *
 * <p><b>Merging:</b> rows of the same match key (the same type) in one file are merged into one row with the summed quantity; the lines are listed in
 * {@code mergedLines} and in the summary. <b>Check token:</b> a SHA-256 fingerprint of the provider id and, for every type of the file that is not an error row,
 * its match key and the current total ("-" when it does not exist yet). The confirm computes it again under a row lock on the existing items; a difference
 * means the stock changed (or the rows are not the checked ones), so nothing is saved and the answer is 409 with a fresh summary.
 */
@Service
public class EquipmentImportServiceImpl implements EquipmentImportService {

    private final EquipmentItemRepository items;
    private final AccountRepository accounts;
    private final ProviderAccess access;
    private final EntitlementService entitlements;
    private final EquipmentStock stock;
    private final EquipmentUploadLimiter uploads;
    private final ActivityLogService activity;
    private final Clock clock;

    public EquipmentImportServiceImpl(EquipmentItemRepository items, AccountRepository accounts, ProviderAccess access, EntitlementService entitlements,
                                      EquipmentStock stock, EquipmentUploadLimiter uploads, ActivityLogService activity, Clock clock) {
        this.items = items;
        this.accounts = accounts;
        this.access = access;
        this.entitlements = entitlements;
        this.stock = stock;
        this.uploads = uploads;
        this.activity = activity;
        this.clock = clock;
    }

    @Override
    @Transactional(readOnly = true)
    public ExportFile template(UUID providerId, boolean xlsx, boolean english) {
        access.load(providerId);
        return xlsx ? EquipmentTemplates.xlsx(english) : EquipmentTemplates.csv(english);
    }

    // ---------------------------------------------------------------- check

    @Override
    @Transactional(readOnly = true)
    public EquipmentCheckResponse check(UUID providerId, MultipartFile file, boolean english) {
        access.load(providerId);
        entitlements.require(providerId, FeatureKey.EQUIPMENT);
        uploads.check(providerId); // every attempt counts, also a refused file
        if (file == null || file.isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "FILE_REQUIRED", "Send the file in the multipart field \"file\".");
        }
        if (file.getSize() > EquipmentFileReader.MAX_BYTES) { // before a single byte is read
            throw new ApiException(HttpStatus.PAYLOAD_TOO_LARGE, "EQUIPMENT_FILE_TOO_LARGE", "The file is too big. The most is 1 MB.");
        }
        byte[] bytes;
        try {
            bytes = file.getBytes();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        List<RawRow> rows = EquipmentFileReader.read(file.getOriginalFilename(), file.getSize(), bytes);
        return evaluate(providerId, rows, english, Set.of());
    }

    // ---------------------------------------------------------------- confirm

    @Override
    @Transactional
    public EquipmentConfirmResponse confirm(UUID providerId, EquipmentConfirmRequest req, boolean english) {
        var provider = access.load(providerId);
        entitlements.require(providerId, FeatureKey.EQUIPMENT);

        // Every row is checked again: the client is not trusted with names, quantities or notes.
        List<RawRow> raw = new ArrayList<>();
        Set<Integer> skipLines = new HashSet<>();
        Map<String, EquipmentConfirmRequest.Row> byKey = new LinkedHashMap<>();
        for (EquipmentConfirmRequest.Row r : req.rows()) {
            Prepared p = prepare(new RawRow(r.line(), r.name(), String.valueOf(r.quantity()), r.note()));
            if (p.errorCode() != null) {
                throw ApiException.withDetails(HttpStatus.BAD_REQUEST, "EQUIPMENT_ROW_INVALID", EquipmentImportMessages.row(p.errorCode(), r.line(), english),
                        Map.of("line", r.line(), "errorCode", p.errorCode()));
            }
            if (byKey.putIfAbsent(p.key(), r) != null) {
                throw bad("EQUIPMENT_DUPLICATE_ROW", "The same type is in two rows (line " + r.line() + "). Send each type once.");
            }
            raw.add(new RawRow(r.line(), r.name(), String.valueOf(r.quantity()), r.note()));
            if (r.skip()) {
                skipLines.add(r.line());
            }
        }
        if (skipLines.size() == req.rows().size()) {
            throw bad("EQUIPMENT_NOTHING_TO_IMPORT", "Every row is skipped: there is nothing to import.");
        }

        // The existing items are locked in a fixed order, then the fingerprint is compared: nothing can change between the check and the write.
        List<EquipmentItemEntity> existing = items.lockByProviderAndKeys(providerId, byKey.keySet());
        Map<String, EquipmentItemEntity> byExistingKey = existing.stream().collect(Collectors.toMap(EquipmentItemEntity::getNameKey, i -> i));
        Map<String, Integer> now = new TreeMap<>();
        for (String key : byKey.keySet()) {
            EquipmentItemEntity i = byExistingKey.get(key);
            now.put(key, i == null ? null : i.getTotalQuantity());
        }
        if (!fingerprint(providerId, now).equals(req.checkToken())) {
            EquipmentCheckResponse fresh = evaluate(providerId, raw, english, skipLines);
            throw ApiException.withDetails(HttpStatus.CONFLICT, "EQUIPMENT_STOCK_CHANGED",
                    "The stock changed since the check. Review the new summary and confirm again.", Map.of("check", fresh));
        }

        LocalDate today = StatsDays.today(clock);
        var me = accounts.getReferenceById(Caller.accountId());
        int created = 0;
        int increased = 0;
        int unchanged = 0;
        int skipped = 0;
        long added = 0;
        List<EquipmentConfirmRequest.Row> ordered = byKey.values().stream().sorted(Comparator.comparing(EquipmentConfirmRequest.Row::line)).toList();
        for (EquipmentConfirmRequest.Row r : ordered) {
            if (r.skip()) {
                skipped++;
                continue;
            }
            String name = EquipmentRules.cleanName(r.name());
            String note = EquipmentRules.cleanNote(r.note());
            String key = EquipmentRules.nameKey(name);
            int quantity = r.quantity();
            EquipmentItemEntity item = byExistingKey.get(key);
            if (item == null) {
                item = new EquipmentItemEntity();
                item.setProvider(provider);
                item.setName(name);
                item.setNameKey(key);
                item.setNote(note);
                item.setTotalQuantity(0);
                item.setCreatedBy(me);
                try {
                    items.saveAndFlush(item);
                } catch (DataIntegrityViolationException e) {
                    throw new ApiException(HttpStatus.CONFLICT, "EQUIPMENT_STOCK_CHANGED", "The stock changed since the check. Run the check again.");
                }
                if (quantity > 0) {
                    stock.change(item, quantity, AdjustmentReason.EXCEL_IMPORT, note, null, today, 0);
                }
                created++;
                added += quantity;
            } else if (quantity > 0) {
                stock.change(item, quantity, AdjustmentReason.EXCEL_IMPORT, note, null, today, 0);
                increased++;
                added += quantity;
            } else {
                unchanged++;
            }
        }
        Map<String, Object> d = new LinkedHashMap<>();
        d.put("created", created);
        d.put("increased", increased);
        d.put("skipped", skipped);
        d.put("addedQuantity", added);
        activity.record(Caller.accountId(), access.actorRole(providerId), providerId, null, ActivityActions.EQUIPMENT_IMPORTED, ActivityActions.TARGET_PROVIDER,
                providerId, d);
        return new EquipmentConfirmResponse(created, increased, skipped, unchanged, added);
    }

    // ---------------------------------------------------------------- evaluation

    /** One row after cleaning: the clean name, the match key, the quantity, the note, or the reason it is no good. */
    private record Prepared(String name, String key, Integer quantity, String note, String errorCode) {
    }

    private static Prepared prepare(RawRow row) {
        String name = EquipmentRules.cleanName(row.name());
        EquipmentRules.Problem np = EquipmentRules.nameProblem(name);
        if (np != null) {
            return new Prepared(name, null, null, null, np.name());
        }
        EquipmentRules.Quantity q = EquipmentRules.parseQuantity(row.quantity());
        String note = EquipmentRules.cleanNote(row.note());
        if (!q.ok()) {
            return new Prepared(name, null, null, note, q.errorCode());
        }
        EquipmentRules.Problem notep = EquipmentRules.noteProblem(note);
        if (notep != null) {
            return new Prepared(name, null, q.value(), note, notep.name());
        }
        return new Prepared(name, EquipmentRules.nameKey(name), q.value(), note, null);
    }

    /** A type of the file after merging. */
    private static final class Agg {
        final String key;
        final String name;
        final int firstLine;
        final List<Integer> lines = new ArrayList<>();
        String note;
        long quantity;

        Agg(String key, String name, int firstLine) {
            this.key = key;
            this.name = name;
            this.firstLine = firstLine;
        }
    }

    /**
     * Builds the answer for the rows: errors, merging, matching against the stock and the summary. {@code skipLines} are the rows the kurum switched
     * to skip (only the fresh summary of a 409 has them).
     */
    private EquipmentCheckResponse evaluate(UUID providerId, List<RawRow> raw, boolean english, Set<Integer> skipLines) {
        List<EquipmentCheckResponse.Row> out = new ArrayList<>();
        Map<String, Agg> merged = new LinkedHashMap<>();
        for (RawRow r : raw) {
            Prepared p = prepare(r);
            if (p.errorCode() != null) {
                out.add(error(r.line(), shown(r.name()), p.quantity(), shown(r.note()), p.errorCode(), english));
                continue;
            }
            Agg a = merged.computeIfAbsent(p.key(), k -> new Agg(k, p.name(), r.line()));
            a.lines.add(r.line());
            a.quantity += p.quantity();
            if (a.note == null) {
                a.note = p.note();
            }
        }
        Map<String, EquipmentItemEntity> existing = merged.isEmpty() ? Map.of()
                : items.findByProvider_IdAndNameKeyIn(providerId, merged.keySet()).stream().collect(Collectors.toMap(EquipmentItemEntity::getNameKey, i -> i));
        Map<String, Integer> totals = new TreeMap<>();
        List<EquipmentCheckResponse.NewItem> newItems = new ArrayList<>();
        List<EquipmentCheckResponse.Increase> increases = new ArrayList<>();
        List<EquipmentCheckResponse.Skipped> skipped = new ArrayList<>();
        List<EquipmentCheckResponse.Merged> mergedList = new ArrayList<>();
        for (Agg a : merged.values()) {
            List<Integer> lines = a.lines.size() > 1 ? List.copyOf(a.lines) : List.of();
            if (a.quantity > EquipmentRules.MAX_QUANTITY) {
                out.add(new EquipmentCheckResponse.Row(a.firstLine, a.name, null, a.note, Status.ERROR, null, null, null, lines, "QUANTITY_TOO_LARGE",
                        EquipmentImportMessages.row("QUANTITY_TOO_LARGE", a.firstLine, english), false));
                continue;
            }
            int quantity = (int) a.quantity;
            EquipmentItemEntity item = existing.get(a.key);
            boolean skip = skipLines.contains(a.firstLine);
            if (item != null && (long) item.getTotalQuantity() + quantity > EquipmentRules.MAX_TOTAL) {
                out.add(new EquipmentCheckResponse.Row(a.firstLine, a.name, quantity, a.note, Status.ERROR, item.getId(), item.getTotalQuantity(), null, lines,
                        "TOTAL_TOO_LARGE", EquipmentImportMessages.row("TOTAL_TOO_LARGE", a.firstLine, english), false));
                continue;
            }
            totals.put(a.key, item == null ? null : item.getTotalQuantity());
            if (a.lines.size() > 1) {
                mergedList.add(new EquipmentCheckResponse.Merged(a.name, List.copyOf(a.lines), quantity));
            }
            if (item == null) {
                out.add(new EquipmentCheckResponse.Row(a.firstLine, a.name, quantity, a.note, Status.NEW, null, null, quantity, lines, null, null, skip));
                if (skip) {
                    skipped.add(new EquipmentCheckResponse.Skipped(a.firstLine, a.name));
                } else {
                    newItems.add(new EquipmentCheckResponse.NewItem(a.firstLine, a.name, quantity));
                }
            } else {
                int current = item.getTotalQuantity();
                out.add(new EquipmentCheckResponse.Row(a.firstLine, a.name, quantity, a.note, Status.EXISTS, item.getId(), current, current + quantity, lines,
                        null, null, skip));
                if (skip) {
                    skipped.add(new EquipmentCheckResponse.Skipped(a.firstLine, a.name));
                } else if (quantity > 0) {
                    increases.add(new EquipmentCheckResponse.Increase(a.firstLine, item.getId(), item.getName(), quantity, current, current + quantity));
                }
            }
        }
        out.sort(Comparator.comparing(EquipmentCheckResponse.Row::line));
        List<EquipmentCheckResponse.RowError> errors = out.stream().filter(r -> r.status() == Status.ERROR)
                .map(r -> new EquipmentCheckResponse.RowError(r.line(), r.errorCode(), r.message())).toList();
        boolean canConfirm = !newItems.isEmpty() || !increases.isEmpty();
        EquipmentCheckResponse.Summary summary = new EquipmentCheckResponse.Summary(newItems.size(), newItems, increases.size(), increases, skipped.size(),
                skipped, errors.size(), errors, mergedList.size(), mergedList, canConfirm);
        return new EquipmentCheckResponse(fingerprint(providerId, totals), raw.size(), out, summary);
    }

    private static EquipmentCheckResponse.Row error(int line, String name, Integer quantity, String note, String code, boolean english) {
        return new EquipmentCheckResponse.Row(line, name, quantity, note, Status.ERROR, null, null, null, List.of(), code,
                EquipmentImportMessages.row(code, line, english), false);
    }

    /** At most 120 characters of a cell are echoed back (a cell of an error row may be huge). */
    private static String shown(String cell) {
        String t = EquipmentRules.cleanName(cell);
        return t == null ? null : t.length() > 120 ? t.substring(0, 120) : t;
    }

    /** The stock fingerprint: SHA-256 over the provider and the sorted "match key = total" pairs ("-" for a type that does not exist). 32 hex characters. */
    static String fingerprint(UUID providerId, Map<String, Integer> totals) {
        StringBuilder sb = new StringBuilder(providerId.toString());
        for (Map.Entry<String, Integer> e : new TreeMap<>(totals).entrySet()) {
            sb.append('\n').append(e.getKey()).append('=').append(e.getValue() == null ? "-" : e.getValue());
        }
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(sb.toString().getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder();
            for (int i = 0; i < 16; i++) {
                hex.append(String.format("%02x", hash[i]));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
