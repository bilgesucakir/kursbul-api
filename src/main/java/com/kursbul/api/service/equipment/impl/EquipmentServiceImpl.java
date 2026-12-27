package com.kursbul.api.service.equipment.impl;

import static com.kursbul.api.util.application.ApplicationSupport.bad;

import com.kursbul.api.dto.common.PageResponse;
import com.kursbul.api.dto.equipment.EquipmentAdjustRequest;
import com.kursbul.api.dto.equipment.EquipmentChangeResponse;
import com.kursbul.api.dto.equipment.EquipmentCreateRequest;
import com.kursbul.api.dto.equipment.EquipmentExistingItem;
import com.kursbul.api.dto.equipment.EquipmentHistoryEntry;
import com.kursbul.api.dto.equipment.EquipmentIncreaseRequest;
import com.kursbul.api.dto.equipment.EquipmentItemResponse;
import com.kursbul.api.dto.equipment.EquipmentListSort;
import com.kursbul.api.dto.equipment.EquipmentUpdateRequest;
import com.kursbul.api.entity.equipment.EquipmentAdjustmentEntity;
import com.kursbul.api.entity.equipment.EquipmentItemEntity;
import com.kursbul.api.entity.equipment.EquipmentLoanEntity;
import com.kursbul.api.entity.equipment.enums.AdjustmentReason;
import com.kursbul.api.entity.plan.enums.FeatureKey;
import com.kursbul.api.exception.ApiException;
import com.kursbul.api.mapper.equipment.EquipmentMapper;
import com.kursbul.api.repository.account.AccountRepository;
import com.kursbul.api.repository.equipment.EquipmentAdjustmentRepository;
import com.kursbul.api.repository.equipment.EquipmentItemRepository;
import com.kursbul.api.repository.equipment.EquipmentLoanRepository;
import com.kursbul.api.security.Caller;
import com.kursbul.api.service.activitylog.ActivityLogService;
import com.kursbul.api.service.equipment.EquipmentService;
import com.kursbul.api.service.equipment.support.EquipmentStock;
import com.kursbul.api.service.membership.EntitlementService;
import com.kursbul.api.service.provider.support.ProviderAccess;
import com.kursbul.api.util.StatsDays;
import com.kursbul.api.util.activitylog.ActivityActions;
import com.kursbul.api.util.attendance.AttendanceRules;
import com.kursbul.api.util.equipment.EquipmentRules;
import com.kursbul.api.util.provider.ProviderSupport;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Equipment types and stock (doc 34). Every stock change locks the item row first and goes through {@link EquipmentStock}, so the numbers are always
 * explained by an adjustment. The log never holds an item name, a student name or a note.
 */
@Service
public class EquipmentServiceImpl implements EquipmentService {

    private final EquipmentItemRepository items;
    private final EquipmentLoanRepository loans;
    private final EquipmentAdjustmentRepository adjustments;
    private final AccountRepository accounts;
    private final ProviderAccess access;
    private final EntitlementService entitlements;
    private final EquipmentStock stock;
    private final EquipmentMapper mapper;
    private final ActivityLogService activity;
    private final Clock clock;

    public EquipmentServiceImpl(EquipmentItemRepository items, EquipmentLoanRepository loans, EquipmentAdjustmentRepository adjustments,
                                AccountRepository accounts, ProviderAccess access, EntitlementService entitlements, EquipmentStock stock,
                                EquipmentMapper mapper, ActivityLogService activity, Clock clock) {
        this.items = items;
        this.loans = loans;
        this.adjustments = adjustments;
        this.accounts = accounts;
        this.access = access;
        this.entitlements = entitlements;
        this.stock = stock;
        this.mapper = mapper;
        this.activity = activity;
        this.clock = clock;
    }

    // ---------------------------------------------------------------- reads (never gated)

    @Override
    @Transactional(readOnly = true)
    public PageResponse<EquipmentItemResponse> list(UUID providerId, String q, EquipmentListSort sort, int page, int size) {
        access.load(providerId);
        Pageable pageable = PageRequest.of(page, size, listOrder(sort));
        String key = q == null ? null : EquipmentRules.nameKey(q);
        Page<Object[]> result = key == null || key.isEmpty()
                ? items.findWithOut(providerId, pageable)
                : items.searchWithOut(providerId, "%" + escape(key) + "%", pageable);
        return PageResponse.of(result, row -> mapper.item((EquipmentItemEntity) row[0], ((Number) row[1]).longValue()));
    }

    /** The fixed whitelist; the id is the last tie breaker. */
    private static Sort listOrder(EquipmentListSort sort) {
        Sort byName = Sort.by(Sort.Order.asc("nameKey"), Sort.Order.asc("id"));
        return switch (sort == null ? EquipmentListSort.NAME_ASC : sort) {
            case NAME_ASC -> byName;
            case NAME_DESC -> Sort.by(Sort.Order.desc("nameKey"), Sort.Order.desc("id"));
            case TOTAL_ASC -> Sort.by(Sort.Order.asc("totalQuantity")).and(byName);
            case TOTAL_DESC -> Sort.by(Sort.Order.desc("totalQuantity")).and(byName);
        };
    }

    @Override
    @Transactional(readOnly = true)
    public EquipmentItemResponse get(UUID providerId, UUID itemId) {
        access.load(providerId);
        EquipmentItemEntity item = find(providerId, itemId);
        return mapper.item(item, stock.out(itemId));
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<EquipmentHistoryEntry> history(UUID providerId, UUID itemId, int page, int size) {
        access.load(providerId);
        find(providerId, itemId);
        long window = (long) (page + 1) * size;
        if (window > EquipmentRules.MAX_HISTORY_WINDOW) {
            throw bad("INVALID_PAGE", "The history can be read up to the first " + EquipmentRules.MAX_HISTORY_WINDOW + " entries.");
        }
        Pageable top = PageRequest.of(0, (int) window);
        List<EquipmentHistoryEntry> merged = new ArrayList<>();
        for (EquipmentLoanEntity l : loans.findByItem_IdOrderByCreatedAtDescIdDesc(itemId, top)) {
            merged.add(new EquipmentHistoryEntry("LOAN", l.getId(), l.getCreatedAt(), AttendanceRules.personName(l.getRecordedBy()), l.getNote(),
                    l.getStudent().getId(), l.getStudent().getFirstName(), l.getStudent().getLastName(), l.getQuantity(), l.isReturnable(),
                    EquipmentMapper.statusOf(l), l.getGivenOn(), l.getExpectedBackOn(), l.getReturnedQuantity(), l.getLostQuantity(), l.getDamagedQuantity(),
                    l.getReturnedOn(), l.getReturnCondition(), null, null, null, null, null));
        }
        for (EquipmentAdjustmentEntity a : adjustments.findByItem_IdOrderByCreatedAtDescIdDesc(itemId, top)) {
            merged.add(new EquipmentHistoryEntry("ADJUSTMENT", a.getId(), a.getCreatedAt(), AttendanceRules.personName(a.getRecordedBy()), a.getNote(),
                    null, null, null, null, null, null, null, null, null, null, null, null, null,
                    a.getDelta(), a.getTotalAfter(), a.getReason(), a.getAdjustedOn(), a.getLoan() == null ? null : a.getLoan().getId()));
        }
        merged.sort(Comparator.comparing(EquipmentHistoryEntry::at).thenComparing(EquipmentHistoryEntry::id).reversed());
        int from = (int) Math.min((long) page * size, merged.size());
        int to = Math.min(from + size, merged.size());
        long total = loans.countByItem_Id(itemId) + adjustments.countByItem_Id(itemId);
        Page<EquipmentHistoryEntry> out = new PageImpl<>(merged.subList(from, to), PageRequest.of(page, size), total);
        return PageResponse.of(out, e -> e);
    }

    // ---------------------------------------------------------------- writes (EQUIPMENT)

    @Override
    @Transactional
    public EquipmentItemResponse create(UUID providerId, EquipmentCreateRequest req) {
        var provider = access.load(providerId);
        entitlements.require(providerId, FeatureKey.EQUIPMENT);
        String name = cleanName(req.name());
        String note = cleanNote(req.note());
        String key = EquipmentRules.nameKey(name);
        items.findByProvider_IdAndNameKey(providerId, key).ifPresent(existing -> {
            throw exists(existing);
        });
        EquipmentItemEntity item = new EquipmentItemEntity();
        item.setProvider(provider);
        item.setName(name);
        item.setNameKey(key);
        item.setNote(note);
        item.setTotalQuantity(0);
        item.setCreatedBy(accounts.getReferenceById(Caller.accountId()));
        try {
            items.saveAndFlush(item);
        } catch (DataIntegrityViolationException e) {
            // Two requests with the same name at once: the unique index let one through.
            throw new ApiException(HttpStatus.CONFLICT, "EQUIPMENT_ALREADY_EXISTS", "This equipment type already exists. Increase its quantity instead.");
        }
        int quantity = req.quantity();
        if (quantity > 0) {
            stock.change(item, quantity, AdjustmentReason.PURCHASED, note, null, StatsDays.today(clock), 0);
        }
        log(providerId, ActivityActions.EQUIPMENT_CREATED, item.getId(), details("quantity", quantity));
        return mapper.item(item, 0);
    }

    @Override
    @Transactional
    public EquipmentItemResponse update(UUID providerId, UUID itemId, EquipmentUpdateRequest req) {
        access.load(providerId);
        entitlements.require(providerId, FeatureKey.EQUIPMENT);
        EquipmentItemEntity item = lock(providerId, itemId);
        if (!req.version().equals(item.getVersion())) {
            throw ProviderSupport.staleVersion();
        }
        String name = cleanName(req.name());
        String note = cleanNote(req.note());
        String key = EquipmentRules.nameKey(name);
        if (!key.equals(item.getNameKey())) {
            items.findByProvider_IdAndNameKey(providerId, key).ifPresent(existing -> {
                throw exists(existing);
            });
        }
        List<String> fields = new ArrayList<>();
        if (!Objects.equals(item.getName(), name)) {
            fields.add("name");
        }
        if (!Objects.equals(item.getNote(), note)) {
            fields.add("note");
        }
        item.setName(name);
        item.setNameKey(key);
        item.setNote(note);
        try {
            items.saveAndFlush(item);
        } catch (DataIntegrityViolationException e) {
            throw new ApiException(HttpStatus.CONFLICT, "EQUIPMENT_ALREADY_EXISTS", "Another equipment type already has this name.");
        }
        if (!fields.isEmpty()) {
            log(providerId, ActivityActions.EQUIPMENT_UPDATED, itemId, details("fields", fields));
        }
        return mapper.item(item, stock.out(itemId));
    }

    @Override
    @Transactional
    public void delete(UUID providerId, UUID itemId) {
        access.load(providerId);
        entitlements.require(providerId, FeatureKey.EQUIPMENT);
        EquipmentItemEntity item = lock(providerId, itemId);
        if (loans.existsByItem_Id(itemId)) {
            throw new ApiException(HttpStatus.CONFLICT, "EQUIPMENT_HAS_LOANS",
                    "This type was given out before, so it cannot be deleted. Its history stays.");
        }
        int total = item.getTotalQuantity();
        items.delete(item);
        items.flush();
        log(providerId, ActivityActions.EQUIPMENT_DELETED, itemId, details("totalQuantity", total));
    }

    @Override
    @Transactional
    public EquipmentChangeResponse increase(UUID providerId, UUID itemId, EquipmentIncreaseRequest req) {
        access.load(providerId);
        entitlements.require(providerId, FeatureKey.EQUIPMENT);
        EquipmentItemEntity item = lock(providerId, itemId);
        String note = cleanNote(req.note());
        int before = item.getTotalQuantity();
        long out = stock.out(itemId);
        stock.change(item, req.quantity(), AdjustmentReason.PURCHASED, note, null, StatsDays.today(clock), out);
        Map<String, Object> d = details("quantity", req.quantity());
        d.put("oldTotal", before);
        d.put("newTotal", item.getTotalQuantity());
        log(providerId, ActivityActions.EQUIPMENT_QUANTITY_INCREASED, itemId, d);
        return new EquipmentChangeResponse(before, item.getTotalQuantity(), mapper.item(item, out));
    }

    @Override
    @Transactional
    public EquipmentChangeResponse adjust(UUID providerId, UUID itemId, EquipmentAdjustRequest req) {
        access.load(providerId);
        entitlements.require(providerId, FeatureKey.EQUIPMENT);
        if (!EquipmentRules.MANUAL_REASONS.contains(req.reason())) {
            throw bad("EQUIPMENT_REASON_INVALID", "The reason must be LOST, DAMAGED or COUNT_CORRECTION.");
        }
        int delta = req.delta();
        if (delta == 0 || (req.reason() != AdjustmentReason.COUNT_CORRECTION && delta > 0)) {
            throw bad("EQUIPMENT_DELTA_INVALID", "LOST and DAMAGED take pieces off (a negative number); the number cannot be 0.");
        }
        EquipmentItemEntity item = lock(providerId, itemId);
        String note = cleanNote(req.note());
        int before = item.getTotalQuantity();
        long out = stock.out(itemId);
        stock.change(item, delta, req.reason(), note, null, StatsDays.today(clock), out);
        Map<String, Object> d = details("delta", delta);
        d.put("reason", req.reason().name());
        d.put("oldTotal", before);
        d.put("newTotal", item.getTotalQuantity());
        log(providerId, ActivityActions.EQUIPMENT_ADJUSTED, itemId, d);
        return new EquipmentChangeResponse(before, item.getTotalQuantity(), mapper.item(item, out));
    }

    // ---------------------------------------------------------------- helpers

    private EquipmentItemEntity find(UUID providerId, UUID itemId) {
        return items.findByIdAndProvider_Id(itemId, providerId).orElseThrow(EquipmentServiceImpl::notFound);
    }

    private EquipmentItemEntity lock(UUID providerId, UUID itemId) {
        return items.lockByIdAndProvider(itemId, providerId).orElseThrow(EquipmentServiceImpl::notFound);
    }

    static ApiException notFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "EQUIPMENT_NOT_FOUND", "Equipment not found.");
    }

    private static ApiException exists(EquipmentItemEntity existing) {
        return ApiException.withDetails(HttpStatus.CONFLICT, "EQUIPMENT_ALREADY_EXISTS",
                "This equipment type already exists. Increase its quantity instead.",
                Map.of("existing", new EquipmentExistingItem(existing.getId(), existing.getName(), existing.getTotalQuantity())));
    }

    static String cleanName(String raw) {
        String name = EquipmentRules.cleanName(raw);
        EquipmentRules.Problem p = EquipmentRules.nameProblem(name);
        if (p != null) {
            throw bad("EQUIPMENT_NAME_INVALID", switch (p) {
                case NAME_TOO_LONG -> "The type may have at most " + EquipmentRules.NAME_MAX + " characters.";
                case NAME_INVALID -> "The type has a character that is not allowed.";
                default -> "The type is required.";
            });
        }
        return name;
    }

    static String cleanNote(String raw) {
        String note = EquipmentRules.cleanNote(raw);
        if (EquipmentRules.noteProblem(note) != null) {
            throw bad("EQUIPMENT_NOTE_INVALID", "The note may have at most " + EquipmentRules.NOTE_MAX + " characters and no control characters.");
        }
        return note;
    }

    private static String escape(String s) {
        return s.replace("!", "!!").replace("%", "!%").replace("_", "!_");
    }

    private static Map<String, Object> details(String key, Object value) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put(key, value);
        return m;
    }

    private void log(UUID providerId, String action, UUID itemId, Map<String, Object> details) {
        activity.record(Caller.accountId(), access.actorRole(providerId), providerId, null, action, ActivityActions.TARGET_EQUIPMENT, itemId, details);
    }
}
