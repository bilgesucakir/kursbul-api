package com.kursbul.api.service.attendance.impl;

import static com.kursbul.api.util.application.ApplicationSupport.bad;

import com.kursbul.api.dto.attendance.AttendanceCounts;
import com.kursbul.api.dto.attendance.AttendanceCreateRequest;
import com.kursbul.api.dto.attendance.AttendanceEntryRequest;
import com.kursbul.api.dto.attendance.AttendanceExistingSession;
import com.kursbul.api.dto.attendance.AttendanceResponse;
import com.kursbul.api.dto.attendance.AttendanceSummaryResponse;
import com.kursbul.api.dto.attendance.AttendanceUpdateRequest;
import com.kursbul.api.dto.attendance.RosterResponse;
import com.kursbul.api.dto.attendance.StudentAttendancePage;
import com.kursbul.api.dto.common.PageResponse;
import com.kursbul.api.entity.attendance.AttendanceEntryEntity;
import com.kursbul.api.entity.attendance.AttendanceEntryId;
import com.kursbul.api.entity.attendance.AttendanceSessionEntity;
import com.kursbul.api.entity.course.CourseEntity;
import com.kursbul.api.entity.plan.enums.FeatureKey;
import com.kursbul.api.entity.student.StudentEntity;
import com.kursbul.api.exception.ApiException;
import com.kursbul.api.mapper.attendance.AttendanceMapper;
import com.kursbul.api.repository.account.AccountRepository;
import com.kursbul.api.repository.attendance.AttendanceEntryRepository;
import com.kursbul.api.repository.attendance.AttendanceSessionRepository;
import com.kursbul.api.repository.course.CourseRepository;
import com.kursbul.api.repository.student.StudentRepository;
import com.kursbul.api.security.Caller;
import com.kursbul.api.service.activitylog.ActivityLogService;
import com.kursbul.api.service.attendance.AttendanceService;
import com.kursbul.api.service.membership.EntitlementService;
import com.kursbul.api.service.provider.support.ProviderAccess;
import com.kursbul.api.util.activitylog.ActivityActions;
import com.kursbul.api.util.attendance.AttendanceRules;
import com.kursbul.api.util.provider.ProviderSupport;
import jakarta.persistence.EntityManager;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The yoklamas of a course (doc 32). The controller lets in the provider's managers only; this class loads every course together with the
 * provider id of the path and every session together with the course of the path, gates the writes with {@code ATTENDANCE}, and keeps the
 * rules in one place: every student of a yoklama was enrolled on its day, and the roster students that were not listed are saved absent.
 */
@Service
public class AttendanceServiceImpl implements AttendanceService {

    private static final Instant LATEST = Instant.parse("2200-01-01T00:00:00Z");

    private final AttendanceSessionRepository sessions;
    private final AttendanceEntryRepository entries;
    private final CourseRepository courses;
    private final StudentRepository students;
    private final AccountRepository accounts;
    private final ProviderAccess access;
    private final EntitlementService entitlements;
    private final AttendanceMapper mapper;
    private final ActivityLogService activity;
    private final EntityManager em;
    private final Clock clock;

    public AttendanceServiceImpl(AttendanceSessionRepository sessions, AttendanceEntryRepository entries, CourseRepository courses, StudentRepository students,
                                 AccountRepository accounts, ProviderAccess access, EntitlementService entitlements, AttendanceMapper mapper,
                                 ActivityLogService activity, EntityManager em, Clock clock) {
        this.sessions = sessions;
        this.entries = entries;
        this.courses = courses;
        this.students = students;
        this.accounts = accounts;
        this.access = access;
        this.entitlements = entitlements;
        this.mapper = mapper;
        this.activity = activity;
        this.em = em;
        this.clock = clock;
    }

    // ---------------------------------------------------------------- reads (never gated)

    @Override
    @Transactional(readOnly = true)
    public RosterResponse roster(UUID providerId, UUID courseId, Instant at) {
        access.load(providerId);
        findCourse(providerId, courseId);
        LocalDate day = AttendanceRules.dayOf(at == null ? clock.instant() : at);
        List<StudentEntity> students = entries.rosterOn(courseId, day).stream().sorted(AttendanceRules.BY_NAME).toList();
        return new RosterResponse(day, students.stream().map(mapper::rosterStudent).toList());
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<AttendanceSummaryResponse> list(UUID providerId, UUID courseId, UUID studentId, LocalDate from, LocalDate to, int page, int size) {
        access.load(providerId);
        findCourse(providerId, courseId);
        if (studentId != null) {
            findStudent(providerId, studentId);
        }
        Instant[] range = range(from, to);
        PageRequest paging = PageRequest.of(page, size, Sort.by(Sort.Order.desc("heldAt"), Sort.Order.desc("id")));
        Page<AttendanceSessionEntity> result = studentId == null ? sessions.findPage(courseId, range[0], range[1], paging)
                : sessions.findPageOfStudent(courseId, studentId, range[0], range[1], paging);
        Map<UUID, long[]> counts = new HashMap<>();
        Map<UUID, Boolean> presence = new HashMap<>();
        if (!result.isEmpty()) {
            List<UUID> ids = result.getContent().stream().map(AttendanceSessionEntity::getId).toList();
            for (Object[] row : sessions.countsOf(ids)) {
                counts.put((UUID) row[0], new long[] {((Number) row[1]).longValue(), ((Number) row[2]).longValue()});
            }
            if (studentId != null) {
                for (Object[] row : entries.presenceOfStudent(studentId, ids)) {
                    presence.put((UUID) row[0], (Boolean) row[1]);
                }
            }
        }
        return PageResponse.of(result, s -> {
            long[] c = counts.getOrDefault(s.getId(), new long[] {0, 0});
            return mapper.summary(s, (int) c[0], (int) c[1], studentId == null ? null : presence.get(s.getId()));
        });
    }

    @Override
    @Transactional(readOnly = true)
    public AttendanceCounts summary(UUID providerId, UUID courseId, UUID studentId, LocalDate from, LocalDate to) {
        access.load(providerId);
        findCourse(providerId, courseId);
        if (studentId != null) {
            findStudent(providerId, studentId);
        }
        Instant[] range = range(from, to);
        if (studentId != null) {
            return counts(entries.countsOfStudentInCourse(studentId, courseId, range[0], range[1]), null);
        }
        return counts(entries.countsOfCourse(courseId, range[0], range[1]), sessions.countInRange(courseId, range[0], range[1]));
    }

    @Override
    @Transactional(readOnly = true)
    public StudentAttendancePage studentAttendance(UUID providerId, UUID studentId, UUID courseId, LocalDate from, LocalDate to, int page, int size) {
        access.load(providerId);
        findStudent(providerId, studentId);
        if (courseId != null) {
            findCourse(providerId, courseId); // a foreign course id is a 404
        }
        Instant[] range = range(from, to);
        PageRequest paging = PageRequest.of(page, size, Sort.by(Sort.Order.desc("session.heldAt"), Sort.Order.desc("session.id")));
        Page<AttendanceEntryEntity> result = courseId == null ? entries.findPageOfStudent(studentId, providerId, range[0], range[1], paging)
                : entries.findPageOfStudentInCourse(studentId, courseId, range[0], range[1], paging);
        AttendanceCounts summary = counts(courseId == null ? entries.countsOfStudent(studentId, providerId, range[0], range[1])
                : entries.countsOfStudentInCourse(studentId, courseId, range[0], range[1]), null);
        return new StudentAttendancePage(summary, result.getContent().stream().map(mapper::studentItem).toList(), result.getNumber(), result.getSize(),
                result.getTotalElements(), result.getTotalPages());
    }

    @Override
    @Transactional(readOnly = true)
    public AttendanceResponse get(UUID providerId, UUID courseId, UUID sessionId) {
        access.load(providerId);
        findCourse(providerId, courseId);
        AttendanceSessionEntity s = findSession(providerId, courseId, sessionId);
        return mapper.detail(s, entries.findOfSession(s.getId()));
    }

    // ---------------------------------------------------------------- writes (ATTENDANCE)

    @Override
    @Transactional
    public AttendanceResponse create(UUID providerId, UUID courseId, AttendanceCreateRequest req) {
        access.load(providerId);
        entitlements.require(providerId, FeatureKey.ATTENDANCE);
        CourseEntity course = findCourse(providerId, courseId);
        Instant heldAt = AttendanceRules.checkHeldAt(req.heldAt(), clock);
        Optional<AttendanceSessionEntity> taken = sessions.findByCourse_IdAndHeldAt(courseId, heldAt);
        if (taken.isPresent()) {
            throw alreadyExists(taken.get());
        }
        Map<UUID, StudentEntity> roster = rosterMap(courseId, AttendanceRules.dayOf(heldAt));
        Map<UUID, AttendanceEntryRequest> chosen = chosen(req.entries());
        for (UUID studentId : chosen.keySet()) {
            if (!roster.containsKey(studentId)) {
                throw notEnrolled();
            }
        }

        AttendanceSessionEntity s = new AttendanceSessionEntity();
        s.setCourse(course);
        s.setHeldAt(heldAt);
        s.setCreatedBy(accounts.getReferenceById(Caller.accountId()));
        s.setUpdatedBy(s.getCreatedBy());
        try {
            sessions.saveAndFlush(s);
        } catch (DataIntegrityViolationException ex) {
            throw alreadyExists(); // two requests racing past the check: the unique index is the last guard
        }
        List<AttendanceEntryEntity> rows = new ArrayList<>();
        for (StudentEntity student : roster.values()) {
            AttendanceEntryRequest in = chosen.get(student.getId());
            rows.add(newEntry(s, student, in != null && Boolean.TRUE.equals(in.present()), in == null ? null : in.note()));
        }
        em.flush();
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("courseId", courseId);
        details.put("present", rows.stream().filter(AttendanceEntryEntity::isPresent).count());
        details.put("absent", rows.stream().filter(e -> !e.isPresent()).count());
        log(providerId, s, ActivityActions.ATTENDANCE_CREATED, details);
        return mapper.detail(s, rows);
    }

    @Override
    @Transactional
    public AttendanceResponse update(UUID providerId, UUID courseId, UUID sessionId, AttendanceUpdateRequest req) {
        access.load(providerId);
        entitlements.require(providerId, FeatureKey.ATTENDANCE);
        findCourse(providerId, courseId);
        AttendanceSessionEntity s = findSession(providerId, courseId, sessionId);
        if (!req.version().equals(s.getVersion())) {
            throw ProviderSupport.staleVersion();
        }
        Instant heldAt = AttendanceRules.checkHeldAt(req.heldAt(), clock);
        boolean timeChanged = !heldAt.equals(s.getHeldAt());
        if (timeChanged) {
            Optional<AttendanceSessionEntity> taken = sessions.findByCourse_IdAndHeldAt(courseId, heldAt);
            if (taken.isPresent()) {
                throw alreadyExists(taken.get());
            }
        }
        Map<UUID, AttendanceEntryEntity> existing = entries.findOfSession(s.getId()).stream()
                .collect(Collectors.toMap(e -> e.getStudent().getId(), e -> e, (a, b) -> a, LinkedHashMap::new));
        Map<UUID, StudentEntity> roster = rosterMap(courseId, AttendanceRules.dayOf(heldAt));
        Map<UUID, AttendanceEntryRequest> chosen = chosen(req.entries());
        // A listed student must be on the roster of the day, or already be in this yoklama (kept when the enrolment changed later).
        for (UUID studentId : chosen.keySet()) {
            if (!roster.containsKey(studentId) && !existing.containsKey(studentId)) {
                throw notEnrolled();
            }
        }
        Map<UUID, StudentEntity> finalStudents = new LinkedHashMap<>(roster);
        for (UUID studentId : chosen.keySet()) {
            finalStudents.computeIfAbsent(studentId, id -> existing.get(id).getStudent());
        }

        int changed = 0;
        List<AttendanceEntryEntity> result = new ArrayList<>();
        for (StudentEntity student : finalStudents.values()) {
            AttendanceEntryRequest in = chosen.get(student.getId());
            boolean present = in != null && Boolean.TRUE.equals(in.present());
            String note = in == null ? null : AttendanceRules.note(in.note());
            AttendanceEntryEntity row = existing.remove(student.getId());
            if (row == null) {
                result.add(newEntry(s, student, present, note));
                changed++;
            } else {
                if (row.isPresent() != present || !Objects.equals(row.getNote(), note)) {
                    row.setPresent(present);
                    row.setNote(note);
                    changed++;
                }
                result.add(row);
            }
        }
        for (AttendanceEntryEntity gone : existing.values()) { // the students that are left over are removed from this yoklama
            em.remove(gone);
            changed++;
        }
        s.setHeldAt(heldAt);
        s.setUpdatedBy(accounts.getReferenceById(Caller.accountId()));
        s.setUpdatedAt(clock.instant()); // a change of entries only must still move the version and the update time
        sessions.saveAndFlush(s);
        em.flush();

        Map<String, Object> details = new LinkedHashMap<>();
        details.put("courseId", courseId);
        details.put("heldAtChanged", timeChanged);
        details.put("entriesChanged", changed);
        log(providerId, s, ActivityActions.ATTENDANCE_UPDATED, details);
        return mapper.detail(s, result);
    }

    @Override
    @Transactional
    public void delete(UUID providerId, UUID courseId, UUID sessionId) {
        access.load(providerId);
        entitlements.require(providerId, FeatureKey.ATTENDANCE);
        findCourse(providerId, courseId);
        AttendanceSessionEntity s = findSession(providerId, courseId, sessionId);
        sessions.delete(s); // the entries go with it (foreign key cascade)
        sessions.flush();
        activity.record(Caller.accountId(), access.actorRole(providerId), providerId, null, ActivityActions.ATTENDANCE_DELETED,
                ActivityActions.TARGET_ATTENDANCE, sessionId, Map.of("courseId", courseId));
    }

    // ---------------------------------------------------------------- helpers

    /** The roster of the day as an ordered map (by name), so the entries are written in one order. */
    private Map<UUID, StudentEntity> rosterMap(UUID courseId, LocalDate day) {
        Map<UUID, StudentEntity> map = new LinkedHashMap<>();
        entries.rosterOn(courseId, day).stream().sorted(AttendanceRules.BY_NAME).forEach(s -> map.put(s.getId(), s));
        return map;
    }

    /** The listed entries by student; a student listed twice is a 400. */
    private static Map<UUID, AttendanceEntryRequest> chosen(List<AttendanceEntryRequest> list) {
        Map<UUID, AttendanceEntryRequest> map = new LinkedHashMap<>();
        for (AttendanceEntryRequest e : list == null ? List.<AttendanceEntryRequest>of() : list) {
            if (map.put(e.studentId(), e) != null) {
                throw bad("ATTENDANCE_DUPLICATE_STUDENT", "A student is listed twice.");
            }
        }
        return map;
    }

    private AttendanceEntryEntity newEntry(AttendanceSessionEntity s, StudentEntity student, boolean present, String note) {
        AttendanceEntryEntity e = new AttendanceEntryEntity();
        e.setId(new AttendanceEntryId(s.getId(), student.getId()));
        e.setSession(s);
        e.setStudent(student);
        e.setPresent(present);
        e.setNote(AttendanceRules.note(note));
        em.persist(e);
        return e;
    }

    /** The [start, end) instants of optional Turkish calendar days (both ends included); 400 {@code INVALID_PERIOD} when from is after to. */
    private static Instant[] range(LocalDate from, LocalDate to) {
        if (from != null && to != null && from.isAfter(to)) {
            throw bad("INVALID_PERIOD", "The start date is after the end date.");
        }
        Instant start = from == null ? AttendanceRules.startOfDay(AttendanceRules.EARLIEST_DAY) : AttendanceRules.startOfDay(from);
        Instant end = to == null ? LATEST : AttendanceRules.startOfDay(to.plusDays(1));
        return new Instant[] {start, end};
    }

    /** From a one row aggregate (marks, present marks); {@code sessionCount} null = the number of marks (one student: a mark is a yoklama). */
    private static AttendanceCounts counts(List<Object[]> rows, Long sessionCount) {
        long total = rows.isEmpty() ? 0 : ((Number) rows.get(0)[0]).longValue();
        long present = rows.isEmpty() ? 0 : ((Number) rows.get(0)[1]).longValue();
        return new AttendanceCounts(sessionCount == null ? total : sessionCount, present, total - present);
    }

    private StudentEntity findStudent(UUID providerId, UUID studentId) {
        return students.findByIdAndProvider_Id(studentId, providerId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "STUDENT_NOT_FOUND", "Student not found."));
    }

    private CourseEntity findCourse(UUID providerId, UUID courseId) {
        return courses.findByIdAndProvider_Id(courseId, providerId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "COURSE_NOT_FOUND", "Course not found."));
    }

    private AttendanceSessionEntity findSession(UUID providerId, UUID courseId, UUID sessionId) {
        return sessions.findOfCourse(sessionId, courseId, providerId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "ATTENDANCE_NOT_FOUND", "Yoklama not found."));
    }

    /** The 409 without details: only for two requests racing past the check (no query is possible once the unique index has refused the insert). */
    private static ApiException alreadyExists() {
        return new ApiException(HttpStatus.CONFLICT, "ATTENDANCE_ALREADY_EXISTS", "There is already a yoklama for this course at this date and time.");
    }

    /** The 409 with {@code details.existing = {id, heldAt, heldDate, heldTime}} of the yoklama that holds the time. */
    private static ApiException alreadyExists(AttendanceSessionEntity existing) {
        ZonedDateTime local = existing.getHeldAt().atZone(AttendanceRules.ZONE);
        return ApiException.withDetails(HttpStatus.CONFLICT, "ATTENDANCE_ALREADY_EXISTS", "There is already a yoklama for this course at this date and time.",
                Map.of("existing", new AttendanceExistingSession(existing.getId(), existing.getHeldAt(), local.toLocalDate(), local.toLocalTime())));
    }

    private static ApiException notEnrolled() {
        return bad("STUDENT_NOT_ENROLLED", "A listed student is not enrolled in this course on that date.");
    }

    private void log(UUID providerId, AttendanceSessionEntity s, String action, Map<String, Object> details) {
        activity.record(Caller.accountId(), access.actorRole(providerId), providerId, null, action, ActivityActions.TARGET_ATTENDANCE, s.getId(), details);
    }
}
