package com.kursbul.api.service.course.impl;

import com.kursbul.api.dto.common.PageResponse;
import com.kursbul.api.dto.course.AcceptingApplicationsRequest;
import com.kursbul.api.dto.course.CourseListSort;
import com.kursbul.api.dto.course.CourseRequest;
import com.kursbul.api.dto.course.CourseResponse;
import com.kursbul.api.dto.course.CourseCountsResponse;
import com.kursbul.api.dto.course.CourseSummaryResponse;
import com.kursbul.api.dto.course.NamedRefResponse;
import com.kursbul.api.dto.course.ScheduleSlotRequest;
import com.kursbul.api.dto.course.ScheduleSlotResponse;
import com.kursbul.api.dto.provider.ProviderResponse;
import com.kursbul.api.entity.common.enums.DisabilityType;
import com.kursbul.api.entity.course.CourseDisabilityTypeEntity;
import com.kursbul.api.entity.course.CourseDisabilityTypeId;
import com.kursbul.api.entity.course.CourseEntity;
import com.kursbul.api.entity.course.CourseOtherFeeEntity;
import com.kursbul.api.entity.course.CourseScheduleSlotEntity;
import com.kursbul.api.entity.course.CourseSubBranchEntity;
import com.kursbul.api.entity.course.CourseSubBranchId;
import com.kursbul.api.entity.course.enums.CourseStatus;
import com.kursbul.api.entity.location.LocationEntity;
import com.kursbul.api.entity.plan.enums.FeatureKey;
import com.kursbul.api.entity.provider.ProviderEntity;
import com.kursbul.api.entity.reference.BranchEntity;
import com.kursbul.api.entity.reference.SubBranchEntity;
import com.kursbul.api.entity.reference.enums.CourseType;
import com.kursbul.api.config.CourseJoinProperties;
import com.kursbul.api.exception.ApiException;
import com.kursbul.api.repository.application.ApplicationRepository;
import com.kursbul.api.repository.course.CourseDisabilityTypeRepository;
import com.kursbul.api.repository.course.CourseRepository;
import com.kursbul.api.repository.course.CourseSubBranchRepository;
import com.kursbul.api.repository.coursejoin.CourseJoinRepository;
import com.kursbul.api.repository.location.LocationRepository;
import com.kursbul.api.repository.reference.BranchRepository;
import com.kursbul.api.repository.reference.SubBranchRepository;
import com.kursbul.api.repository.student.CourseEnrolmentRepository;
import com.kursbul.api.security.Caller;
import com.kursbul.api.service.activitylog.ActivityLogService;
import com.kursbul.api.service.course.CourseService;
import com.kursbul.api.service.image.support.ImageViews;
import com.kursbul.api.service.membership.EntitlementService;
import com.kursbul.api.service.membership.MembershipService;
import com.kursbul.api.service.provider.ProviderService;
import com.kursbul.api.service.provider.support.ProviderAccess;
import com.kursbul.api.util.activitylog.ActivityActions;
import com.kursbul.api.util.SortSupport;
import com.kursbul.api.util.Text;
import com.kursbul.api.util.course.CourseRules;
import com.kursbul.api.util.course.CourseRules.Normalized;
import com.kursbul.api.util.provider.ProviderSupport;
import jakarta.persistence.EntityManager;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.Order;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Courses of a provider (doc 02 "Course", doc 16). The controller lets in the provider's managers (OWNER and STAFF)
 * and admins; this class looks every course up together with the provider id of the path (another provider's course
 * is a 404), applies the rules of {@link CourseRules} plus the branch / location lookups, and writes the activity log
 * in the same transaction.
 */
@Service
public class CourseServiceImpl implements CourseService {

    static final String COPY_SUFFIX = " (kopya)";
    static final int MAX_NAME = 150;
    private static final ZoneId ISTANBUL = ZoneId.of("Europe/Istanbul");
    private static final Set<String> DISCOUNT_FIELDS = Set.of("discountType", "discountValue", "discountEndsAt");

    private final CourseRepository courses;
    private final CourseSubBranchRepository courseSubBranches;
    private final CourseDisabilityTypeRepository courseDisabilityTypes;
    private final BranchRepository branches;
    private final SubBranchRepository subBranches;
    private final LocationRepository locations;
    private final ApplicationRepository applications;
    private final CourseEnrolmentRepository enrolments;
    private final ImageViews imageViews;
    private final ProviderAccess access;
    private final ProviderService providers;
    private final ActivityLogService activity;
    private final EntityManager em;
    private final Clock clock;
    private final MembershipService membership;
    private final EntitlementService entitlements;
    private final CourseJoinRepository joins;
    private final CourseJoinProperties joinProps;

    public CourseServiceImpl(CourseRepository courses, CourseSubBranchRepository courseSubBranches,
                             CourseDisabilityTypeRepository courseDisabilityTypes, BranchRepository branches,
                             SubBranchRepository subBranches, LocationRepository locations, ApplicationRepository applications,
                             ProviderAccess access, ProviderService providers, ActivityLogService activity, EntityManager em,
                             Clock clock, ImageViews imageViews, MembershipService membership,
                             EntitlementService entitlements, CourseEnrolmentRepository enrolments,
                             CourseJoinRepository joins, CourseJoinProperties joinProps) {
        this.joins = joins;
        this.joinProps = joinProps;
        this.enrolments = enrolments;
        this.membership = membership;
        this.entitlements = entitlements;
        this.imageViews = imageViews;
        this.courses = courses;
        this.courseSubBranches = courseSubBranches;
        this.courseDisabilityTypes = courseDisabilityTypes;
        this.branches = branches;
        this.subBranches = subBranches;
        this.locations = locations;
        this.applications = applications;
        this.access = access;
        this.providers = providers;
        this.activity = activity;
        this.em = em;
        this.clock = clock;
    }

    // ---------------------------------------------------------------- read

    @Override
    @Transactional(readOnly = true)
    public PageResponse<CourseSummaryResponse> list(UUID providerId, CourseStatus status, CourseType type, String q, CourseListSort sort, int page, int size) {
        access.load(providerId);
        String needle = Text.trimToNull(q) == null ? null : "%" + Text.escapeLike(Text.fold(Text.normalizeName(q))) + "%";
        Specification<CourseEntity> spec = (root, query, cb) -> {
            List<Predicate> p = new ArrayList<>();
            p.add(cb.equal(root.get("provider").get("id"), providerId));
            if (status != null) {
                p.add(cb.equal(root.get("status"), status));
            }
            if (type != null) {
                p.add(cb.equal(root.get("type"), type));
            }
            if (needle != null) {
                p.add(cb.like(SortSupport.fold(cb, root.get("name")), needle, '\\'));
            }
            if (SortSupport.isRowQuery(query)) {
                query.orderBy(listOrder(sort, root, cb));
            }
            return cb.and(p.toArray(new Predicate[0]));
        };
        Page<CourseEntity> result = courses.findAll(spec, PageRequest.of(page, size));
        // One query for the branch names of the whole page (no N+1).
        Set<Integer> branchIds = result.getContent().stream().filter(c -> c.getBranch() != null)
                .map(c -> c.getBranch().getId()).collect(Collectors.toSet());
        Map<Integer, BranchEntity> branchById = new HashMap<>();
        if (!branchIds.isEmpty()) {
            branches.findAllById(branchIds).forEach(b -> branchById.put(b.getId(), b));
        }
        // Two grouped queries for the badges of the whole page (no N+1).
        Map<UUID, Long> newApplications = new HashMap<>();
        Map<UUID, Long> pendingJoins = new HashMap<>();
        if (!result.isEmpty()) {
            List<UUID> ids = result.getContent().stream().map(CourseEntity::getId).toList();
            applications.countUnseenByCourse(ids).forEach(r -> newApplications.put((UUID) r[0], (Long) r[1]));
            joins.countPendingByCourse(ids, clock.instant().minus(joinProps.pendingTtl())).forEach(r -> pendingJoins.put((UUID) r[0], (Long) r[1]));
        }
        return PageResponse.of(result, c -> toSummary(c, c.getBranch() == null ? null : branchById.get(c.getBranch().getId()),
                newApplications.getOrDefault(c.getId(), 0L), pendingJoins.getOrDefault(c.getId(), 0L)));
    }

    @Override
    @Transactional(readOnly = true)
    public CourseCountsResponse counts(UUID providerId, CourseType type) {
        access.load(providerId);
        Map<CourseStatus, Long> byStatus = new java.util.EnumMap<>(CourseStatus.class);
        long total = 0;
        for (CourseStatus s : CourseStatus.values()) {
            long n = courses.count((root, q, cb) -> type == null
                    ? cb.and(cb.equal(root.get("provider").get("id"), providerId), cb.equal(root.get("status"), s))
                    : cb.and(cb.equal(root.get("provider").get("id"), providerId), cb.equal(root.get("status"), s), cb.equal(root.get("type"), type)));
            byStatus.put(s, n);
            total += n;
        }
        return new CourseCountsResponse(total, byStatus);
    }

    /** The fixed whitelist (doc 16); the last orders are tie breakers so a page never repeats or skips a row. */
    private static List<Order> listOrder(CourseListSort sort, Root<CourseEntity> root, CriteriaBuilder cb) {
        CourseListSort s = sort == null ? CourseListSort.NEWEST : sort;
        return switch (s) {
            case NEWEST -> List.of(cb.desc(root.get("updatedAt")), cb.desc(root.get("id")));
            case OLDEST -> List.of(cb.asc(root.get("updatedAt")), cb.asc(root.get("id")));
            case NAME_ASC -> List.of(cb.asc(SortSupport.fold(cb, root.get("name"))), cb.asc(root.get("name")), cb.asc(root.get("id")));
            case NAME_DESC -> List.of(cb.desc(SortSupport.fold(cb, root.get("name"))), cb.desc(root.get("name")), cb.desc(root.get("id")));
        };
    }

    @Override
    @Transactional(readOnly = true)
    public CourseResponse get(UUID providerId, UUID courseId) {
        access.load(providerId);
        return toResponse(find(providerId, courseId));
    }

    // ---------------------------------------------------------------- create / update / delete

    @Override
    @Transactional
    public CourseResponse create(UUID providerId, CourseRequest req) {
        ProviderEntity provider = access.load(providerId);
        Normalized n = CourseRules.normalize(req, provider.getProviderType());
        Refs refs = resolve(providerId, n);

        CourseEntity c = new CourseEntity();
        c.setProvider(provider);
        c.setStatus(CourseStatus.DRAFT);
        c.setAcceptingApplications(true);
        apply(c, n, refs);
        replaceSlots(c, n.slots());
        replaceFees(c, n.otherFees());
        courses.saveAndFlush(c);
        replaceSubBranches(c, refs.subBranches());
        replaceDisabilityTypes(c, n.disabilityTypes());

        activity.record(Caller.accountId(), access.actorRole(providerId), providerId, null, ActivityActions.COURSE_CREATED,
                ActivityActions.TARGET_COURSE, c.getId(), Map.of("type", c.getType().name()));
        return toResponse(c);
    }

    @Override
    @Transactional
    public CourseResponse update(UUID providerId, UUID courseId, CourseRequest req) {
        ProviderEntity provider = access.load(providerId);
        CourseEntity c = find(providerId, courseId);
        requireVersion(req.version(), c);
        requireNotArchived(c);
        Normalized n = CourseRules.normalize(req, provider.getProviderType());
        Refs refs = resolve(providerId, n);

        Map<String, Object> before = snapshot(c, subBranchIdsOf(c), disabilityTypesOf(c));
        boolean hadReminder = c.getDuesReminderStartDay() != null;
        boolean hadWindow = c.getDuesWindowStart() != null;
        apply(c, n, refs);
        replaceSlots(c, n.slots());
        replaceFees(c, n.otherFees());
        c.setUpdatedAt(clock.instant()); // always touch the row, so every successful update bumps the version
        courses.saveAndFlush(c);
        replaceSubBranches(c, refs.subBranches());
        replaceDisabilityTypes(c, n.disabilityTypes());
        Map<String, Object> after = snapshot(c, new TreeSet<>(refs.subBranches().keySet()), n.disabilityTypes());

        List<String> changed = new ArrayList<>();
        after.forEach((k, v) -> {
            if (!Objects.equals(before.get(k), v)) {
                changed.add(k);
            }
        });
        // The discount has its own entry (doc 16); COURSE_UPDATED keeps naming the other fields.
        List<String> discountChanged = changed.stream().filter(DISCOUNT_FIELDS::contains).toList();
        changed.removeAll(discountChanged);
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("fields", changed);
        activity.record(Caller.accountId(), access.actorRole(providerId), providerId, null, ActivityActions.COURSE_UPDATED,
                ActivityActions.TARGET_COURSE, c.getId(), details);
        if (hadReminder && c.getDuesReminderStartDay() == null) {
            activity.record(Caller.accountId(), access.actorRole(providerId), providerId, null, ActivityActions.DUES_REMINDER_CLEARED,
                    ActivityActions.TARGET_COURSE, c.getId(), Map.of("reason", "BILLING_CHANGED"));
        }
        if (hadWindow && c.getDuesWindowStart() == null) {
            activity.record(Caller.accountId(), access.actorRole(providerId), providerId, null, ActivityActions.DUES_WINDOW_CLEARED,
                    ActivityActions.TARGET_COURSE, c.getId(), Map.of("reason", "BILLING_CHANGED"));
        }
        if (!discountChanged.isEmpty()) {
            activity.record(Caller.accountId(), access.actorRole(providerId), providerId, null, ActivityActions.COURSE_DISCOUNT_CHANGED,
                    ActivityActions.TARGET_COURSE, c.getId(), Map.of("fields", discountChanged));
        }
        return toResponse(c);
    }

    @Override
    @Transactional
    public void delete(UUID providerId, UUID courseId) {
        access.load(providerId);
        CourseEntity c = find(providerId, courseId);
        if (applications.countByCourse_Id(courseId) > 0) {
            throw new ApiException(HttpStatus.CONFLICT, "COURSE_HAS_APPLICATIONS",
                    "This course has applications and cannot be deleted. Archive it instead.");
        }
        if (enrolments.existsByCourse_Id(courseId)) {
            throw new ApiException(HttpStatus.CONFLICT, "COURSE_HAS_STUDENTS",
                    "This course has students (current or past) and cannot be deleted. Archive it instead.");
        }
        courses.delete(c);
        courses.flush();
        activity.record(Caller.accountId(), access.actorRole(providerId), providerId, null, ActivityActions.COURSE_DELETED,
                ActivityActions.TARGET_COURSE, courseId, null);
    }

    // ---------------------------------------------------------------- lifecycle

    @Override
    @Transactional
    public CourseResponse publish(UUID providerId, UUID courseId) {
        ProviderEntity provider = access.load(providerId);
        CourseEntity c = find(providerId, courseId);
        if (c.getStatus() != CourseStatus.DRAFT) {
            throw invalidState(c.getStatus() == CourseStatus.ARCHIVED
                    ? "An archived course cannot be published. Duplicate it instead." : "The course is already published.");
        }
        // The paywall (doc 27): publishing needs a running membership (a free month counts), and room under MAX_COURSES. Both do nothing while enforcement is off.
        membership.requirePublishing(providerId);
        entitlements.requireBelowLimit(providerId, FeatureKey.MAX_COURSES, courses.countByProvider_IdAndStatus(providerId, CourseStatus.PUBLISHED));
        if (c.getAdminHoldAt() != null) {
            throw new ApiException(HttpStatus.CONFLICT, "COURSE_ON_ADMIN_HOLD", "An admin took this course down. It can be published again after the admin releases it.");
        }
        ProviderResponse.Completeness completeness = providers.completeness(providerId);
        if (!completeness.complete()) {
            throw new ApiException(HttpStatus.CONFLICT, "PROVIDER_INCOMPLETE",
                    "Complete the provider page before publishing a course. Missing: " + String.join(", ", completeness.missing()));
        }
        // The provider type may have changed since the course was saved.
        CourseRules.checkLocationMode(provider.getProviderType(), c.getLocationMode());
        c.setStatus(CourseStatus.PUBLISHED);
        c.setPublishedAt(clock.instant());
        courses.saveAndFlush(c);
        activity.record(Caller.accountId(), access.actorRole(providerId), providerId, null, ActivityActions.COURSE_PUBLISHED,
                ActivityActions.TARGET_COURSE, courseId, null);
        return toResponse(c);
    }

    @Override
    @Transactional
    public CourseResponse unpublish(UUID providerId, UUID courseId) {
        access.load(providerId);
        CourseEntity c = find(providerId, courseId);
        if (c.getStatus() != CourseStatus.PUBLISHED) {
            throw invalidState("Only a published course can be unpublished.");
        }
        c.setStatus(CourseStatus.DRAFT);
        c.setPublishedAt(null);
        courses.saveAndFlush(c);
        activity.record(Caller.accountId(), access.actorRole(providerId), providerId, null, ActivityActions.COURSE_UNPUBLISHED,
                ActivityActions.TARGET_COURSE, courseId, null);
        return toResponse(c);
    }

    @Override
    @Transactional
    public CourseResponse archive(UUID providerId, UUID courseId) {
        access.load(providerId);
        CourseEntity c = find(providerId, courseId);
        if (c.getStatus() == CourseStatus.ARCHIVED) {
            throw invalidState("The course is already archived.");
        }
        c.setStatus(CourseStatus.ARCHIVED);
        c.setAcceptingApplications(false);
        courses.saveAndFlush(c);
        activity.record(Caller.accountId(), access.actorRole(providerId), providerId, null, ActivityActions.COURSE_ARCHIVED,
                ActivityActions.TARGET_COURSE, courseId, null);
        return toResponse(c);
    }

    /** A new draft with the same content, named "name (kopya)". Allowed for every status (an archived course too). */
    @Override
    @Transactional
    public CourseResponse duplicate(UUID providerId, UUID courseId) {
        ProviderEntity provider = access.load(providerId);
        CourseEntity src = find(providerId, courseId);
        Set<Integer> subIds = subBranchIdsOf(src);
        Set<DisabilityType> types = disabilityTypesOf(src);

        CourseEntity c = new CourseEntity();
        c.setProvider(provider);
        c.setStatus(CourseStatus.DRAFT);
        c.setAcceptingApplications(true);
        c.setType(src.getType());
        c.setLessonFormat(src.getLessonFormat());
        String name = src.getName();
        c.setName(name.length() + COPY_SUFFIX.length() > MAX_NAME
                ? name.substring(0, MAX_NAME - COPY_SUFFIX.length()) + COPY_SUFFIX : name + COPY_SUFFIX);
        c.setDescription(src.getDescription());
        c.setBranch(src.getBranch());
        c.setCustomBranchName(src.getCustomBranchName());
        c.setPara(src.getPara());
        c.setLocationMode(src.getLocationMode());
        c.setLocation(src.getLocation());
        c.setGender(src.getGender());
        c.setAgeMin(src.getAgeMin());
        c.setAgeMax(src.getAgeMax());
        c.setGradeMin(src.getGradeMin());
        c.setGradeMax(src.getGradeMax());
        c.setAllGradeLevels(src.getAllGradeLevels());
        c.setLevel(src.getLevel());
        c.setTryoutRequired(src.getTryoutRequired());
        c.setFreeTrial(src.getFreeTrial());
        c.setDisabilityApproach(src.getDisabilityApproach());
        c.setDisabilityOtherText(src.getDisabilityOtherText());
        c.setAdaptationsText(src.getAdaptationsText());
        c.setCompanionAllowed(src.getCompanionAllowed());
        c.setHealthWarnings(src.getHealthWarnings());
        c.setHealthReportRequired(src.getHealthReportRequired());
        c.setPeriodType(src.getPeriodType());
        c.setStartDate(src.getStartDate());
        c.setEndDate(src.getEndDate());
        c.setFree(src.getFree());
        c.setPriceAmount(src.getPriceAmount());
        c.setCurrency(src.getCurrency());
        c.setBillingPeriod(src.getBillingPeriod());
        c.setPriceNotes(src.getPriceNotes());
        c.setDiscountType(src.getDiscountType());
        c.setDiscountValue(src.getDiscountValue());
        c.setDiscountEndsAt(src.getDiscountEndsAt());
        c.setEquipmentNeeded(src.getEquipmentNeeded());
        c.setEquipmentProvided(src.getEquipmentProvided());
        c.setEquipmentBuy(src.getEquipmentBuy());
        c.setEquipmentRent(src.getEquipmentRent());
        c.setEquipmentDescription(src.getEquipmentDescription());
        c.setEquipmentCostNote(src.getEquipmentCostNote());
        c.setHasOtherFees(src.getHasOtherFees());
        c.setCapacity(src.getCapacity());
        c.setInstructorCount(src.getInstructorCount());
        c.setInstructorNames(src.getInstructorNames());
        replaceSlots(c, src.getScheduleSlots().stream()
                .map(s -> new ScheduleSlotRequest(s.getDayOfWeek().intValue(), s.getStartTime(), s.getEndTime())).toList());
        replaceFees(c, src.getOtherFees().stream().sorted(Comparator.comparing(CourseOtherFeeEntity::getSortOrder))
                .map(CourseOtherFeeEntity::getName).toList());
        courses.saveAndFlush(c);
        Map<Integer, SubBranchEntity> subs = new LinkedHashMap<>();
        if (!subIds.isEmpty()) {
            subBranches.findWithBranchByIdIn(subIds).forEach(s -> subs.put(s.getId(), s));
        }
        replaceSubBranches(c, subs);
        replaceDisabilityTypes(c, types);

        Map<String, Object> details = new LinkedHashMap<>();
        details.put("sourceCourseId", courseId.toString());
        activity.record(Caller.accountId(), access.actorRole(providerId), providerId, null, ActivityActions.COURSE_DUPLICATED,
                ActivityActions.TARGET_COURSE, c.getId(), details);
        return toResponse(c);
    }

    @Override
    @Transactional
    public CourseResponse setAccepting(UUID providerId, UUID courseId, AcceptingApplicationsRequest req) {
        access.load(providerId);
        CourseEntity c = find(providerId, courseId);
        requireVersion(req.version(), c);
        requireNotArchived(c);
        c.setAcceptingApplications(req.accepting());
        c.setUpdatedAt(clock.instant());
        courses.saveAndFlush(c);
        activity.record(Caller.accountId(), access.actorRole(providerId), providerId, null, ActivityActions.COURSE_UPDATED,
                ActivityActions.TARGET_COURSE, courseId, Map.of("fields", List.of("acceptingApplications")));
        return toResponse(c);
    }

    // ---------------------------------------------------------------- helpers

    private CourseEntity find(UUID providerId, UUID courseId) {
        return courses.findByIdAndProvider_Id(courseId, providerId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "COURSE_NOT_FOUND", "Course not found."));
    }

    private static void requireVersion(Integer sent, CourseEntity c) {
        if (sent == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VERSION_REQUIRED", "Send the version you are editing.");
        }
        if (!sent.equals(c.getVersion())) {
            throw ProviderSupport.staleVersion();
        }
    }

    private static void requireNotArchived(CourseEntity c) {
        if (c.getStatus() == CourseStatus.ARCHIVED) {
            throw new ApiException(HttpStatus.CONFLICT, "COURSE_ARCHIVED", "An archived course cannot be changed. Duplicate it instead.");
        }
    }

    private static ApiException invalidState(String message) {
        return new ApiException(HttpStatus.CONFLICT, "INVALID_COURSE_STATE", message);
    }

    /** What the request refers to, after the checks that need the database. */
    private record Refs(BranchEntity branch, Map<Integer, SubBranchEntity> subBranches, LocationEntity location) {
    }

    private Refs resolve(UUID providerId, Normalized n) {
        BranchEntity branch = null;
        Map<Integer, SubBranchEntity> subs = new LinkedHashMap<>();
        if (n.branchId() != null) {
            branch = branches.findWithCategoryById(n.branchId()).filter(b -> Boolean.TRUE.equals(b.getActive()))
                    .orElseThrow(() -> CourseRules.bad("UNKNOWN_BRANCH", "The branch does not exist."));
            if (branch.getCategory().getType() != n.type()) {
                throw CourseRules.bad("TYPE_BRANCH_MISMATCH", "The branch belongs to another course type than the one given.");
            }
            if (!n.subBranchIds().isEmpty()) {
                for (SubBranchEntity s : subBranches.findWithBranchByIdIn(n.subBranchIds())) {
                    if (!s.getBranch().getId().equals(branch.getId()) || !Boolean.TRUE.equals(s.getActive())) {
                        throw CourseRules.bad("SUB_BRANCH_MISMATCH", "Every sub-branch must belong to the chosen branch.");
                    }
                    subs.put(s.getId(), s);
                }
                if (subs.size() != n.subBranchIds().size()) {
                    throw CourseRules.bad("SUB_BRANCH_MISMATCH", "Every sub-branch must exist and belong to the chosen branch.");
                }
            }
        }
        LocationEntity location = null;
        if (n.locationId() != null) {
            location = locations.findOfProvider(n.locationId(), providerId)
                    .orElseThrow(() -> CourseRules.bad("UNKNOWN_LOCATION", "The location does not exist or belongs to another provider."));
        }
        return new Refs(branch, subs, location);
    }

    private static void apply(CourseEntity c, Normalized n, Refs refs) {
        c.setType(n.type());
        c.setLessonFormat(n.lessonFormat());
        c.setName(n.name());
        c.setDescription(n.description());
        c.setBranch(refs.branch());
        c.setCustomBranchName(n.customBranchName());
        c.setPara(n.para());
        c.setLocationMode(n.locationMode());
        c.setLocation(refs.location());
        c.setGender(n.gender());
        c.setAgeMin(n.ageMin());
        c.setAgeMax(n.ageMax());
        c.setGradeMin(n.gradeMin());
        c.setGradeMax(n.gradeMax());
        c.setAllGradeLevels(n.allGradeLevels());
        c.setLevel(n.level());
        c.setTryoutRequired(n.tryoutRequired());
        c.setFreeTrial(n.freeTrial());
        c.setDisabilityApproach(n.disabilityApproach());
        c.setDisabilityOtherText(n.disabilityOtherText());
        c.setAdaptationsText(n.adaptationsText());
        c.setCompanionAllowed(n.companionAllowed());
        c.setHealthWarnings(n.healthWarnings());
        c.setHealthReportRequired(n.healthReportRequired());
        c.setPeriodType(n.periodType());
        c.setStartDate(n.startDate());
        c.setEndDate(n.endDate());
        c.setFree(n.free());
        c.setPriceAmount(n.priceAmount());
        c.setCurrency(n.currency());
        c.setBillingPeriod(n.billingPeriod());
        if (Boolean.TRUE.equals(n.free()) || n.billingPeriod() != com.kursbul.api.entity.course.enums.BillingPeriod.MONTHLY) {
            // The payment reminder (doc 33 section 17) exists for a MONTHLY course with aidat only.
            c.setDuesReminderStartDay(null);
            c.setDuesReminderEndDay(null);
        }
        if (Boolean.TRUE.equals(n.free()) || n.billingPeriod() != com.kursbul.api.entity.course.enums.BillingPeriod.ONE_TIME) {
            // The payment dates (doc 33 section 18) exist for a ONE_TIME course with a fee only.
            c.setDuesWindowStart(null);
            c.setDuesWindowEnd(null);
        }
        c.setPriceNotes(n.priceNotes());
        c.setDiscountType(n.discountType());
        c.setDiscountValue(n.discountValue());
        c.setDiscountEndsAt(n.discountEndsAt());
        c.setEquipmentNeeded(n.equipmentNeeded());
        c.setEquipmentProvided(n.equipmentProvided());
        c.setEquipmentBuy(n.equipmentBuy());
        c.setEquipmentRent(n.equipmentRent());
        c.setEquipmentDescription(n.equipmentDescription());
        c.setEquipmentCostNote(n.equipmentCostNote());
        c.setHasOtherFees(n.hasOtherFees());
        c.setCapacity(n.capacity());
        c.setInstructorCount(n.instructorCount());
        c.setInstructorNames(n.instructorNames());
    }

    private static void replaceSlots(CourseEntity c, List<ScheduleSlotRequest> slots) {
        c.getScheduleSlots().clear();
        for (ScheduleSlotRequest s : slots) {
            CourseScheduleSlotEntity e = new CourseScheduleSlotEntity();
            e.setCourse(c);
            e.setDayOfWeek(s.dayOfWeek().shortValue());
            e.setStartTime(s.startTime());
            e.setEndTime(s.endTime());
            c.getScheduleSlots().add(e);
        }
    }

    private static void replaceFees(CourseEntity c, List<String> names) {
        c.getOtherFees().clear();
        for (int i = 0; i < names.size(); i++) {
            CourseOtherFeeEntity e = new CourseOtherFeeEntity();
            e.setCourse(c);
            e.setName(names.get(i));
            e.setSortOrder(i);
            c.getOtherFees().add(e);
        }
    }

    /** Adds and removes single rows (a delete + insert of the same key in one flush would hit the primary key). */
    private void replaceSubBranches(CourseEntity c, Map<Integer, SubBranchEntity> wanted) {
        Set<Integer> have = new TreeSet<>();
        for (CourseSubBranchEntity e : courseSubBranches.findByCourseId(c.getId())) {
            Integer sid = e.getId().getSubBranchId();
            if (wanted.containsKey(sid)) {
                have.add(sid);
            } else {
                courseSubBranches.delete(e);
            }
        }
        wanted.forEach((sid, sub) -> {
            if (!have.contains(sid)) {
                CourseSubBranchEntity e = new CourseSubBranchEntity();
                e.setId(new CourseSubBranchId(c.getId(), sid));
                e.setCourse(c);
                e.setSubBranch(sub);
                em.persist(e);
            }
        });
        em.flush();
    }

    private void replaceDisabilityTypes(CourseEntity c, Set<DisabilityType> wanted) {
        Set<DisabilityType> have = EnumSet.noneOf(DisabilityType.class);
        for (CourseDisabilityTypeEntity e : courseDisabilityTypes.findByCourseId(c.getId())) {
            DisabilityType t = e.getId().getDisabilityType();
            if (wanted.contains(t)) {
                have.add(t);
            } else {
                courseDisabilityTypes.delete(e);
            }
        }
        for (DisabilityType t : wanted) {
            if (!have.contains(t)) {
                CourseDisabilityTypeEntity e = new CourseDisabilityTypeEntity();
                e.setId(new CourseDisabilityTypeId(c.getId(), t));
                e.setCourse(c);
                em.persist(e);
            }
        }
        em.flush();
    }

    private Set<Integer> subBranchIdsOf(CourseEntity c) {
        Set<Integer> ids = new TreeSet<>();
        courseSubBranches.findByCourseId(c.getId()).forEach(e -> ids.add(e.getId().getSubBranchId()));
        return ids;
    }

    private Set<DisabilityType> disabilityTypesOf(CourseEntity c) {
        Set<DisabilityType> types = EnumSet.noneOf(DisabilityType.class);
        courseDisabilityTypes.findByCourseId(c.getId()).forEach(e -> types.add(e.getId().getDisabilityType()));
        return types;
    }

    /** Field name to comparable value, for the activity log: only the NAMES of changed fields are logged, never values. */
    private static Map<String, Object> snapshot(CourseEntity c, Set<Integer> subBranchIds, Set<DisabilityType> types) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("type", c.getType());
        m.put("lessonFormat", c.getLessonFormat());
        m.put("name", c.getName());
        m.put("description", c.getDescription());
        m.put("branch", c.getBranch() == null ? null : c.getBranch().getId());
        m.put("customBranchName", c.getCustomBranchName());
        m.put("subBranches", subBranchIds.stream().sorted().toList());
        m.put("para", c.getPara());
        m.put("locationMode", c.getLocationMode());
        m.put("location", c.getLocation() == null ? null : c.getLocation().getId());
        m.put("gender", c.getGender());
        m.put("ageMin", c.getAgeMin());
        m.put("ageMax", c.getAgeMax());
        m.put("gradeMin", c.getGradeMin());
        m.put("gradeMax", c.getGradeMax());
        m.put("allGradeLevels", c.getAllGradeLevels());
        m.put("level", c.getLevel());
        m.put("tryoutRequired", c.getTryoutRequired());
        m.put("freeTrial", c.getFreeTrial());
        m.put("disabilityApproach", c.getDisabilityApproach());
        m.put("disabilityTypes", types.stream().sorted().toList());
        m.put("disabilityOtherText", c.getDisabilityOtherText());
        m.put("adaptationsText", c.getAdaptationsText());
        m.put("companionAllowed", c.getCompanionAllowed());
        m.put("healthWarnings", c.getHealthWarnings());
        m.put("healthReportRequired", c.getHealthReportRequired());
        m.put("periodType", c.getPeriodType());
        m.put("startDate", c.getStartDate());
        m.put("endDate", c.getEndDate());
        m.put("scheduleSlots", c.getScheduleSlots().stream()
                .map(s -> s.getDayOfWeek() + " " + s.getStartTime() + "-" + s.getEndTime()).sorted().toList());
        m.put("free", c.getFree());
        m.put("priceAmount", c.getPriceAmount() == null ? null : c.getPriceAmount().stripTrailingZeros().toPlainString());
        m.put("currency", c.getCurrency());
        m.put("billingPeriod", c.getBillingPeriod());
        m.put("priceNotes", c.getPriceNotes());
        m.put("discountType", c.getDiscountType());
        m.put("discountValue", c.getDiscountValue() == null ? null : c.getDiscountValue().stripTrailingZeros().toPlainString());
        m.put("discountEndsAt", c.getDiscountEndsAt());
        m.put("equipmentNeeded", c.getEquipmentNeeded());
        m.put("equipmentProvided", c.getEquipmentProvided());
        m.put("equipmentBuy", c.getEquipmentBuy());
        m.put("equipmentRent", c.getEquipmentRent());
        m.put("equipmentDescription", c.getEquipmentDescription());
        m.put("equipmentCostNote", c.getEquipmentCostNote());
        m.put("hasOtherFees", c.getHasOtherFees());
        m.put("otherFees", c.getOtherFees().stream().sorted(Comparator.comparing(CourseOtherFeeEntity::getSortOrder))
                .map(CourseOtherFeeEntity::getName).toList());
        m.put("capacity", c.getCapacity());
        m.put("instructorCount", c.getInstructorCount());
        m.put("instructorNames", c.getInstructorNames());
        return m;
    }

    // ---------------------------------------------------------------- responses

    /** Today on the Istanbul calendar: a discount ending today still shows today. */
    private LocalDate today() {
        return LocalDate.now(clock.withZone(ISTANBUL));
    }

    private static NamedRefResponse ref(BranchEntity b) {
        return b == null ? null : new NamedRefResponse(b.getId(), b.getSlug(), b.getNameTr(), b.getNameEn());
    }

    private CourseSummaryResponse toSummary(CourseEntity c, BranchEntity branch, long newApplicationCount, long pendingJoinCount) {
        return new CourseSummaryResponse(c.getId(), c.getVersion(), c.getStatus(), c.getType(), c.getLessonFormat(), c.getName(),
                ref(branch), c.getCustomBranchName(), c.getLocationMode(), c.getAgeMin(), c.getAgeMax(), c.getGradeMin(),
                c.getGradeMax(), Boolean.TRUE.equals(c.getAllGradeLevels()), Boolean.TRUE.equals(c.getFree()),
                c.getPriceAmount(), c.getCurrency(), c.getBillingPeriod(), CourseRules.discountedPrice(c.getDiscountType(), c.getDiscountValue(), c.getPriceAmount()),
                CourseRules.isDiscountActive(c.getDiscountType(), c.getDiscountEndsAt(), today()), Boolean.TRUE.equals(c.getAcceptingApplications()),
                c.getAdminHoldAt() != null, c.getAdminHoldNote(), newApplicationCount, pendingJoinCount, c.getPublishedAt(), c.getUpdatedAt());
    }

    private CourseResponse toResponse(CourseEntity c) {
        List<NamedRefResponse> subs = courseSubBranches.findByCourseId(c.getId()).stream()
                .map(CourseSubBranchEntity::getSubBranch)
                .sorted(Comparator.comparing(SubBranchEntity::getId))
                .map(s -> new NamedRefResponse(s.getId(), s.getSlug(), s.getNameTr(), s.getNameEn())).toList();
        List<DisabilityType> types = disabilityTypesOf(c).stream().sorted().toList();
        List<ScheduleSlotResponse> slots = c.getScheduleSlots().stream()
                .sorted(Comparator.comparing(CourseScheduleSlotEntity::getDayOfWeek).thenComparing(CourseScheduleSlotEntity::getStartTime))
                .map(s -> new ScheduleSlotResponse(s.getDayOfWeek(), s.getStartTime(), s.getEndTime())).toList();
        long minutes = c.getScheduleSlots().stream().mapToLong(s -> Duration.between(s.getStartTime(), s.getEndTime()).toMinutes()).sum();
        double hours = Math.round(minutes / 60.0 * 100.0) / 100.0;
        List<String> fees = c.getOtherFees().stream().sorted(Comparator.comparing(CourseOtherFeeEntity::getSortOrder))
                .map(CourseOtherFeeEntity::getName).toList();
        return new CourseResponse(c.getId(), c.getVersion(), c.getProvider().getId(), c.getStatus(), c.getType(), c.getLessonFormat(),
                c.getName(), c.getDescription(), ref(c.getBranch()), c.getCustomBranchName(), subs, Boolean.TRUE.equals(c.getPara()),
                c.getLocationMode(), c.getLocation() == null ? null : c.getLocation().getId(), c.getGender(), c.getAgeMin(),
                c.getAgeMax(), c.getGradeMin(), c.getGradeMax(), Boolean.TRUE.equals(c.getAllGradeLevels()), c.getLevel(),
                Boolean.TRUE.equals(c.getTryoutRequired()), Boolean.TRUE.equals(c.getFreeTrial()), c.getDisabilityApproach(), types,
                c.getDisabilityOtherText(), c.getAdaptationsText(), c.getCompanionAllowed(), c.getHealthWarnings(),
                Boolean.TRUE.equals(c.getHealthReportRequired()), c.getPeriodType(), c.getStartDate(), c.getEndDate(), slots,
                slots.size(), hours, Boolean.TRUE.equals(c.getFree()), c.getPriceAmount(), c.getCurrency(), c.getBillingPeriod(),
                c.getPriceNotes(), c.getDiscountType(), c.getDiscountValue(), c.getDiscountEndsAt(),
                CourseRules.discountedPrice(c.getDiscountType(), c.getDiscountValue(), c.getPriceAmount()),
                CourseRules.isDiscountActive(c.getDiscountType(), c.getDiscountEndsAt(), today()), Boolean.TRUE.equals(c.getEquipmentNeeded()), Boolean.TRUE.equals(c.getEquipmentProvided()),
                Boolean.TRUE.equals(c.getEquipmentBuy()), Boolean.TRUE.equals(c.getEquipmentRent()), c.getEquipmentDescription(),
                c.getEquipmentCostNote(), Boolean.TRUE.equals(c.getHasOtherFees()), fees, c.getCapacity(),
                Boolean.TRUE.equals(c.getAcceptingApplications()), c.getInstructorCount(), c.getInstructorNames(),
                c.getAdminHoldAt() != null, c.getAdminHoldNote(), imageViews.coursePhotos(c.getId()), c.getPublishedAt(), c.getCreatedAt(), c.getUpdatedAt());
    }
}
