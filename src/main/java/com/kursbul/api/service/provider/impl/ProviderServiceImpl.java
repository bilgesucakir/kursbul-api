package com.kursbul.api.service.provider.impl;

import static com.kursbul.api.util.provider.ProviderSupport.staleVersion;

import com.kursbul.api.dto.image.ImageResponse;
import com.kursbul.api.dto.provider.KeyPersonRequest;
import com.kursbul.api.dto.provider.KeyPersonResponse;
import com.kursbul.api.dto.provider.ProviderRequest;
import com.kursbul.api.dto.provider.ProviderResponse;
import com.kursbul.api.entity.activitylog.enums.ActorRole;
import com.kursbul.api.entity.common.enums.DisabilityType;
import com.kursbul.api.entity.image.enums.ImageKind;
import com.kursbul.api.entity.plan.PlanEntity;
import com.kursbul.api.entity.provider.ProviderDisabilityTypeEntity;
import com.kursbul.api.entity.provider.ProviderDisabilityTypeId;
import com.kursbul.api.entity.provider.ProviderEntity;
import com.kursbul.api.entity.provider.ProviderKeyPersonEntity;
import com.kursbul.api.entity.provider.ProviderMemberEntity;
import com.kursbul.api.entity.provider.ProviderMemberId;
import com.kursbul.api.entity.provider.ProviderWorkingDayEntity;
import com.kursbul.api.entity.provider.ProviderWorkingDayId;
import com.kursbul.api.repository.provider.ProviderWorkingDayRepository;
import com.kursbul.api.util.provider.WorkingHoursRules;
import com.kursbul.api.entity.provider.enums.ProviderDisabilityApproach;
import com.kursbul.api.entity.provider.enums.ProviderMemberRole;
import com.kursbul.api.entity.provider.enums.ProviderType;
import com.kursbul.api.exception.ApiException;
import com.kursbul.api.repository.account.AccountRepository;
import com.kursbul.api.repository.location.LocationRepository;
import com.kursbul.api.repository.plan.PlanRepository;
import com.kursbul.api.repository.provider.ProviderDisabilityTypeRepository;
import com.kursbul.api.repository.provider.ProviderKeyPersonRepository;
import com.kursbul.api.repository.provider.ProviderMemberRepository;
import com.kursbul.api.repository.provider.ProviderRepository;
import com.kursbul.api.repository.provider.ProviderServiceAreaRepository;
import com.kursbul.api.security.Caller;
import com.kursbul.api.service.activitylog.ActivityLogService;
import com.kursbul.api.service.image.support.ImageViews;
import com.kursbul.api.service.provider.ProviderService;
import com.kursbul.api.service.provider.support.ProviderAccess;
import com.kursbul.api.util.Text;
import com.kursbul.api.util.activitylog.ActivityActions;
import com.kursbul.api.util.provider.ProviderRules;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceException;
import java.time.Clock;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Provider pages (doc 02, doc 15): create, read, full update, and the computed completeness.
 * The caller's right to be here is checked by the controller ({@code @PreAuthorize}) and {@link ProviderAccess}.
 */
@Service
public class ProviderServiceImpl implements ProviderService {

    public static final String DEFAULT_PLAN_CODE = "DEFAULT";

    private final ProviderRepository providers;
    private final ProviderMemberRepository members;
    private final ProviderKeyPersonRepository keyPeople;
    private final ProviderDisabilityTypeRepository disabilityTypes;
    private final ProviderServiceAreaRepository serviceAreas;
    private final ProviderWorkingDayRepository workingDays;
    private final LocationRepository locations;
    private final PlanRepository plans;
    private final AccountRepository accounts;
    private final ImageViews imageViews;
    private final ProviderAccess access;
    private final ActivityLogService activity;
    private final EntityManager em;
    private final Clock clock;

    public ProviderServiceImpl(ProviderRepository providers, ProviderMemberRepository members, ProviderKeyPersonRepository keyPeople,
                               ProviderDisabilityTypeRepository disabilityTypes, ProviderServiceAreaRepository serviceAreas,
                               LocationRepository locations, PlanRepository plans, AccountRepository accounts, ProviderAccess access,
                               ActivityLogService activity, EntityManager em, Clock clock, ImageViews imageViews,
                               ProviderWorkingDayRepository workingDays) {
        this.imageViews = imageViews;
        this.workingDays = workingDays;
        this.providers = providers;
        this.members = members;
        this.keyPeople = keyPeople;
        this.disabilityTypes = disabilityTypes;
        this.serviceAreas = serviceAreas;
        this.locations = locations;
        this.plans = plans;
        this.accounts = accounts;
        this.access = access;
        this.activity = activity;
        this.em = em;
        this.clock = clock;
    }

    @Override
    @Transactional
    public ProviderResponse create(ProviderRequest req) {
        UUID accountId = Caller.accountId();
        if (members.findByAccountId(accountId).isPresent()) {
            throw alreadyMember();
        }
        Normalized n = normalize(req);
        PlanEntity plan = plans.findByCode(DEFAULT_PLAN_CODE)
                .orElseThrow(() -> new IllegalStateException("The DEFAULT plan is missing (migration V9)."));
        ProviderEntity p = new ProviderEntity();
        apply(p, n);
        p.setPlan(plan);
        if (req.monthlySummaryEmail() != null) {
            p.setMonthlySummaryEmail(req.monthlySummaryEmail());
        }
        providers.saveAndFlush(p);

        ProviderMemberEntity owner = new ProviderMemberEntity();
        owner.setId(new ProviderMemberId(p.getId(), accountId));
        owner.setProvider(p);
        owner.setAccount(accounts.getReferenceById(accountId));
        owner.setRole(ProviderMemberRole.OWNER);
        em.persist(owner);
        try {
            em.flush(); // surfaces a race on UNIQUE (account_id): another request made this account a member first
        } catch (PersistenceException e) {
            throw alreadyMember();
        }
        replaceDisabilityTypes(p, n.disabilityTypes());
        replaceKeyPeople(p, n.keyPeople());
        replaceWorkingDays(p, n.hours());

        activity.record(accountId, ActorRole.OWNER, p.getId(), null, ActivityActions.PROVIDER_CREATED,
                ActivityActions.TARGET_PROVIDER, p.getId(), Map.of("providerType", p.getProviderType().name()));
        return toResponse(p);
    }

    @Override
    @Transactional(readOnly = true)
    public ProviderResponse get(UUID providerId) {
        return toResponse(access.load(providerId));
    }

    /** The provider an account manages. 404 NO_PROVIDER when it manages none. The controller checks self-or-admin. */
    @Override
    @Transactional(readOnly = true)
    public ProviderResponse getForAccount(UUID accountId) {
        ProviderMemberEntity member = members.findByAccountId(accountId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NO_PROVIDER", "This account does not manage a provider."));
        return toResponse(access.load(member.getId().getProviderId()));
    }

    @Override
    @Transactional
    public ProviderResponse update(UUID providerId, ProviderRequest req) {
        return doUpdate(providerId, req, false);
    }

    /** Admin edit path: {@code workingHours} null in the request clears the hours (the owner's PUT keeps them, like monthlySummaryEmail). */
    @Override
    @Transactional
    public ProviderResponse updateReplacingWorkingHours(UUID providerId, ProviderRequest req) {
        return doUpdate(providerId, req, true);
    }

    private ProviderResponse doUpdate(UUID providerId, ProviderRequest req, boolean nullClearsHours) {
        boolean keepHours = !nullClearsHours && req.workingHours() == null;
        ProviderEntity p = access.load(providerId);
        if (req.version() == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VERSION_REQUIRED", "Send the version you are editing.");
        }
        if (!req.version().equals(p.getVersion())) {
            throw staleVersion();
        }
        Normalized n = normalize(req);

        List<String> changed = new ArrayList<>();
        changed(changed, "providerType", p.getProviderType(), n.type());
        changed(changed, "name", p.getName(), n.name());
        changed(changed, "description", p.getDescription(), n.description());
        changed(changed, "phone", p.getPhone(), n.phone());
        changed(changed, "email", p.getEmail(), n.email());
        changed(changed, "website", p.getWebsite(), n.website());
        changed(changed, "socialLinks", p.getSocialLinks(), n.socialLinks());
        changed(changed, "workingHoursText", p.getWorkingHoursText(), n.workingHoursText());
        changed(changed, "ageMin", p.getAgeMin(), n.ageMin());
        changed(changed, "ageMax", p.getAgeMax(), n.ageMax());
        changed(changed, "activitiesText", p.getActivitiesText(), n.activitiesText());
        changed(changed, "activeAthleteCount", p.getActiveAthleteCount(), n.activeAthleteCount());
        changed(changed, "worksWithDisabilities", p.getWorksWithDisabilities(), n.worksWithDisabilities());
        changed(changed, "disabilityApproach", p.getDisabilityApproach(), n.disabilityApproach());
        changed(changed, "disabilityOtherText", p.getDisabilityOtherText(), n.disabilityOtherText());
        changed(changed, "staffExperienceText", p.getStaffExperienceText(), n.staffExperienceText());
        changed(changed, "disabilityNotes", p.getDisabilityNotes(), n.disabilityNotes());
        if (req.monthlySummaryEmail() != null) {
            if (req.monthlySummaryEmail() != p.isMonthlySummaryEmail()) {
                access.requireOwnerOrAdmin(providerId); // the mail goes to the owners: only they switch it
            }
            changed(changed, "monthlySummaryEmail", p.isMonthlySummaryEmail(), req.monthlySummaryEmail());
            p.setMonthlySummaryEmail(req.monthlySummaryEmail());
        }
        Boolean oldHolidaysClosed = p.getPublicHolidaysClosed();
        Boolean newHolidaysClosed = n.hours() == null ? null : n.hours().publicHolidaysClosed();
        boolean holidayFlagChanged = !keepHours && !Objects.equals(oldHolidaysClosed, newHolidaysClosed);
        apply(p, n);
        if (keepHours) {
            p.setPublicHolidaysClosed(oldHolidaysClosed); // left out on the owner's PUT: the stored hours stay
        }
        // Always touch the row, so every successful update bumps the version, also when only the child lists changed.
        p.setUpdatedAt(clock.instant());

        if (replaceDisabilityTypes(p, n.disabilityTypes())) {
            changed.add("disabilityTypes");
        }
        if (replaceKeyPeople(p, n.keyPeople())) {
            changed.add("keyPeople");
        }
        if ((!keepHours && replaceWorkingDays(p, n.hours())) || holidayFlagChanged) {
            changed.add("workingHours");
        }
        providers.saveAndFlush(p);

        Map<String, Object> details = new LinkedHashMap<>();
        details.put("fields", changed);
        activity.record(Caller.accountId(), access.actorRole(providerId), providerId, null, ActivityActions.PROVIDER_UPDATED,
                ActivityActions.TARGET_PROVIDER, providerId, details);
        return toResponse(p);
    }

    /**
     * Can this provider publish courses? CLUB, SCHOOL and MUNICIPALITY need a primary location; an INDIVIDUAL needs a
     * primary location or a service area. Step 3 refuses to publish a course while {@code complete} is false.
     */
    @Override
    @Transactional(readOnly = true)
    public ProviderResponse.Completeness completeness(UUID providerId) {
        return completeness(access.load(providerId));
    }

    private ProviderResponse.Completeness completeness(ProviderEntity p) {
        boolean primary = locations.existsPrimary(p.getId());
        List<String> missing = new ArrayList<>();
        if (p.getProviderType() == ProviderType.INDIVIDUAL) {
            if (!primary && !serviceAreas.existsForProvider(p.getId())) {
                missing.add("PRIMARY_LOCATION_OR_SERVICE_AREA");
            }
        } else if (!primary) {
            missing.add("PRIMARY_LOCATION");
        }
        return new ProviderResponse.Completeness(missing.isEmpty(), List.copyOf(missing));
    }

    // ---------------------------------------------------------------- response

    private ProviderResponse toResponse(ProviderEntity p) {
        UUID id = p.getId();
        List<DisabilityType> types = disabilityTypes.findByProviderId(id).stream()
                .map(t -> t.getId().getDisabilityType()).sorted().toList();
        List<KeyPersonResponse> people = keyPeople.findByProvider_IdOrderBySortOrderAsc(id).stream()
                .map(k -> new KeyPersonResponse(k.getId(), k.getName(), k.getTitle(), k.getPhone(), k.getEmail())).toList();
        Map<String, String> social = null;
        if (p.getSocialLinks() != null) {
            social = new LinkedHashMap<>();
            for (Map.Entry<String, Object> e : p.getSocialLinks().entrySet()) {
                social.put(e.getKey(), String.valueOf(e.getValue()));
            }
        }
        ProviderMemberRole myRole = access.roleOf(id, Caller.accountId()).orElse(null);
        Map<ImageKind, ImageResponse> pictures = imageViews.providerImages(id);
        return new ProviderResponse(id, p.getVersion(), !Boolean.FALSE.equals(p.getActive()), p.isMonthlySummaryEmail(), p.getProviderType(), p.getName(), p.getDescription(), p.getPhone(),
                p.getEmail(), p.getWebsite(), social,
                WorkingHoursRules.toResponse(p.getPublicHolidaysClosed(), workingDays.findByProviderId(id)), p.getWorkingHoursText(),
                p.getAgeMin() == null ? null : p.getAgeMin().intValue(), p.getAgeMax() == null ? null : p.getAgeMax().intValue(),
                p.getActivitiesText(), p.getActiveAthleteCount(), p.getWorksWithDisabilities(), p.getDisabilityApproach(), types,
                p.getDisabilityOtherText(), p.getStaffExperienceText(), p.getDisabilityNotes(), people,
                p.getPlan().getCode(), pictures.get(ImageKind.PROVIDER_LOGO), pictures.get(ImageKind.PROVIDER_COVER), myRole,
                completeness(p), p.getCreatedAt(), p.getUpdatedAt());
    }

    // ---------------------------------------------------------------- input rules

    /** The request after trimming and validation; nothing here is stored yet. */
    private record Normalized(ProviderType type, String name, String description, String phone, String email, String website,
                              Map<String, Object> socialLinks, String workingHoursText, Short ageMin, Short ageMax,
                              String activitiesText, Integer activeAthleteCount, Boolean worksWithDisabilities,
                              ProviderDisabilityApproach disabilityApproach, Set<DisabilityType> disabilityTypes,
                              String disabilityOtherText, String staffExperienceText, String disabilityNotes,
                              List<KeyPersonRequest> keyPeople, WorkingHoursRules.Valid hours) {
    }

    private Normalized normalize(ProviderRequest req) {
        String phone = ProviderRules.normalizePhone(req.phone());
        String email = Text.normalizeEmail(Text.trimToNull(req.email()));
        if (phone == null && email == null) {
            throw bad("CONTACT_REQUIRED", "Give a phone number or an email address (at least one).");
        }
        String website = ProviderRules.httpUrl(req.website(), 300);
        Map<String, Object> social = ProviderRules.socialLinks(req.socialLinks());
        if (req.ageMin() != null && req.ageMax() != null && req.ageMin() > req.ageMax()) {
            throw bad("INVALID_AGE_RANGE", "The minimum age cannot be higher than the maximum age.");
        }

        boolean works = Boolean.TRUE.equals(req.worksWithDisabilities());
        Set<DisabilityType> types = EnumSet.noneOf(DisabilityType.class);
        if (req.disabilityTypes() != null) {
            types.addAll(req.disabilityTypes());
        }
        String otherText = Text.trimToNull(req.disabilityOtherText());
        if (works) {
            if (req.disabilityApproach() == null) {
                throw bad("DISABILITY_APPROACH_REQUIRED", "Choose the approach: inclusive, disability-specific or both.");
            }
            if (types.isEmpty()) {
                throw bad("DISABILITY_TYPES_REQUIRED", "Choose at least one disability type.");
            }
            if (types.contains(DisabilityType.OTHER) && otherText == null) {
                throw bad("DISABILITY_OTHER_TEXT_REQUIRED", "Describe the other disability type.");
            }
            if (!types.contains(DisabilityType.OTHER) && otherText != null) {
                throw bad("DISABILITY_INFO_INCONSISTENT", "The other-type text is only for the OTHER disability type.");
            }
        } else if (req.disabilityApproach() != null || !types.isEmpty() || otherText != null) {
            throw bad("DISABILITY_INFO_INCONSISTENT", "Approach, types and other-type text need worksWithDisabilities = true.");
        }

        List<KeyPersonRequest> people = new ArrayList<>();
        if (req.keyPeople() != null && !req.keyPeople().isEmpty()) {
            if (req.providerType() != ProviderType.CLUB && req.providerType() != ProviderType.SCHOOL) {
                throw bad("KEY_PEOPLE_NOT_ALLOWED", "Key people are only for clubs and schools.");
            }
            for (KeyPersonRequest k : req.keyPeople()) {
                people.add(new KeyPersonRequest(k.name().trim(), Text.trimToNull(k.title()), ProviderRules.normalizePhone(k.phone()),
                        Text.normalizeEmail(Text.trimToNull(k.email()))));
            }
        }
        return new Normalized(req.providerType(), req.name().trim(), Text.trimToNull(req.description()), phone, email, website,
                social, Text.trimToNull(req.workingHoursText()),
                req.ageMin() == null ? null : req.ageMin().shortValue(), req.ageMax() == null ? null : req.ageMax().shortValue(),
                Text.trimToNull(req.activitiesText()), req.activeAthleteCount(),
                req.worksWithDisabilities(), works ? req.disabilityApproach() : null, types, otherText,
                Text.trimToNull(req.staffExperienceText()), Text.trimToNull(req.disabilityNotes()), people,
                WorkingHoursRules.validate(req.workingHours()));
    }

    private static void apply(ProviderEntity p, Normalized n) {
        p.setProviderType(n.type());
        p.setName(n.name());
        p.setDescription(n.description());
        p.setPhone(n.phone());
        p.setEmail(n.email());
        p.setWebsite(n.website());
        p.setSocialLinks(n.socialLinks());
        p.setWorkingHoursText(n.workingHoursText());
        p.setAgeMin(n.ageMin());
        p.setAgeMax(n.ageMax());
        p.setActivitiesText(n.activitiesText());
        p.setActiveAthleteCount(n.activeAthleteCount());
        p.setWorksWithDisabilities(n.worksWithDisabilities());
        p.setDisabilityApproach(n.disabilityApproach());
        p.setDisabilityOtherText(n.disabilityOtherText());
        p.setStaffExperienceText(n.staffExperienceText());
        p.setDisabilityNotes(n.disabilityNotes());
        p.setPublicHolidaysClosed(n.hours() == null ? null : n.hours().publicHolidaysClosed());
    }

    /**
     * Writes the 7 working days (updating rows in place, because a delete + insert of the same key in one flush would hit the
     * primary key); null deletes them all. Says whether any day differs. The holiday flag is part of {@link #apply}.
     */
    private boolean replaceWorkingDays(ProviderEntity p, WorkingHoursRules.Valid wanted) {
        Map<Short, ProviderWorkingDayEntity> have = new LinkedHashMap<>();
        for (ProviderWorkingDayEntity e : workingDays.findByProviderId(p.getId())) {
            have.put(e.getId().getDayOfWeek(), e);
        }
        boolean changed = false;
        if (wanted == null) {
            for (ProviderWorkingDayEntity e : have.values()) {
                workingDays.delete(e);
                changed = true;
            }
            return changed;
        }
        for (WorkingHoursRules.Row row : wanted.rows()) {
            ProviderWorkingDayEntity e = have.get(row.dayOfWeek());
            if (e == null) {
                e = new ProviderWorkingDayEntity();
                e.setId(new ProviderWorkingDayId(p.getId(), row.dayOfWeek()));
                e.setProvider(p);
                e.setOpen(row.open());
                e.setOpensAt(row.opensAt());
                e.setClosesAt(row.closesAt());
                em.persist(e);
                changed = true;
            } else if (e.isOpen() != row.open() || !Objects.equals(e.getOpensAt(), row.opensAt())
                    || !Objects.equals(e.getClosesAt(), row.closesAt())) {
                e.setOpen(row.open());
                e.setOpensAt(row.opensAt());
                e.setClosesAt(row.closesAt());
                changed = true;
            }
        }
        return changed;
    }

    /** Adds and removes single rows (a delete + insert of the same key in one flush would hit the primary key). */
    private boolean replaceDisabilityTypes(ProviderEntity p, Set<DisabilityType> wanted) {
        List<ProviderDisabilityTypeEntity> existing = disabilityTypes.findByProviderId(p.getId());
        Set<DisabilityType> have = EnumSet.noneOf(DisabilityType.class);
        boolean changed = false;
        for (ProviderDisabilityTypeEntity e : existing) {
            DisabilityType type = e.getId().getDisabilityType();
            if (wanted.contains(type)) {
                have.add(type);
            } else {
                disabilityTypes.delete(e);
                changed = true;
            }
        }
        for (DisabilityType type : wanted) {
            if (!have.contains(type)) {
                ProviderDisabilityTypeEntity e = new ProviderDisabilityTypeEntity();
                e.setId(new ProviderDisabilityTypeId(p.getId(), type));
                e.setProvider(p);
                em.persist(e);
                changed = true;
            }
        }
        return changed;
    }

    /** Replaces the whole list (new ids), and says whether anything differs. */
    private boolean replaceKeyPeople(ProviderEntity p, List<KeyPersonRequest> wanted) {
        List<ProviderKeyPersonEntity> existing = keyPeople.findByProvider_IdOrderBySortOrderAsc(p.getId());
        boolean same = existing.size() == wanted.size();
        for (int i = 0; same && i < existing.size(); i++) {
            ProviderKeyPersonEntity e = existing.get(i);
            KeyPersonRequest w = wanted.get(i);
            same = Objects.equals(e.getName(), w.name()) && Objects.equals(e.getTitle(), w.title())
                    && Objects.equals(e.getPhone(), w.phone()) && Objects.equals(e.getEmail(), w.email());
        }
        if (same) {
            return false;
        }
        keyPeople.deleteAll(existing);
        for (int i = 0; i < wanted.size(); i++) {
            KeyPersonRequest w = wanted.get(i);
            ProviderKeyPersonEntity k = new ProviderKeyPersonEntity();
            k.setProvider(p);
            k.setName(w.name());
            k.setTitle(w.title());
            k.setPhone(w.phone());
            k.setEmail(w.email());
            k.setSortOrder(i);
            keyPeople.save(k);
        }
        return true;
    }

    private static void changed(List<String> out, String field, Object oldValue, Object newValue) {
        if (!Objects.equals(oldValue, newValue)) {
            out.add(field);
        }
    }

    private static ApiException bad(String code, String message) {
        return new ApiException(HttpStatus.BAD_REQUEST, code, message);
    }

    private static ApiException alreadyMember() {
        return new ApiException(HttpStatus.CONFLICT, "ALREADY_PROVIDER_MEMBER",
                "This account already manages a provider. An account can manage only one.");
    }

}
