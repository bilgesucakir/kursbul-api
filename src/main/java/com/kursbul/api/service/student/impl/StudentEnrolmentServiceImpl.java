package com.kursbul.api.service.student.impl;

import com.kursbul.api.entity.account.AccountEntity;
import com.kursbul.api.entity.activitylog.enums.ActorRole;
import com.kursbul.api.entity.application.ApplicationEntity;
import com.kursbul.api.entity.course.CourseEntity;
import com.kursbul.api.entity.student.CourseEnrolmentEntity;
import com.kursbul.api.entity.student.StudentEntity;
import com.kursbul.api.entity.student.enums.StudentSource;
import com.kursbul.api.entity.student.enums.StudentStatus;
import com.kursbul.api.exception.ApiException;
import com.kursbul.api.repository.account.AccountRepository;
import com.kursbul.api.repository.student.CourseEnrolmentRepository;
import com.kursbul.api.repository.student.StudentRepository;
import com.kursbul.api.service.activitylog.ActivityLogService;
import com.kursbul.api.service.student.StudentEnrolmentService;
import com.kursbul.api.util.Text;
import com.kursbul.api.util.activitylog.ActivityActions;
import com.kursbul.api.util.dues.DuesRules;
import com.kursbul.api.util.student.StudentRules;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import java.time.Clock;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** See {@link StudentEnrolmentService}. The activity entries hold ids and enum values only (doc 11). */
@Service
public class StudentEnrolmentServiceImpl implements StudentEnrolmentService {

    private final StudentRepository students;
    private final CourseEnrolmentRepository enrolments;
    private final AccountRepository accounts;
    private final ActivityLogService activity;
    private final Clock clock;
    private final EntityManager em;

    public StudentEnrolmentServiceImpl(StudentRepository students, CourseEnrolmentRepository enrolments, AccountRepository accounts,
                                       ActivityLogService activity, Clock clock, EntityManager em) {
        this.em = em;
        this.students = students;
        this.enrolments = enrolments;
        this.accounts = accounts;
        this.activity = activity;
        this.clock = clock;
    }

    @Override
    @Transactional
    public void openForAcceptedApplication(ApplicationEntity a, UUID actorAccountId, ActorRole actorRole) {
        CourseEntity course = a.getCourse();
        UUID providerId = course.getProvider().getId();
        UUID accountId = a.getAccount().getId();
        LocalDate today = StudentRules.today(clock);

        StudentEntity s = findExisting(providerId, accountId, a);
        if (s == null) {
            s = create(a, actorAccountId, today);
            record(actorAccountId, actorRole, providerId, s, ActivityActions.STUDENT_CREATED, Map.of("source", StudentSource.APPLICATION.name()));
        } else if (s.getStatus() == StudentStatus.PASSIVE) {
            s.setStatus(StudentStatus.ACTIVE);
            students.saveAndFlush(s);
            record(actorAccountId, actorRole, providerId, s, ActivityActions.STUDENT_STATUS_CHANGED, Map.of("from", "PASSIVE", "to", "ACTIVE"));
        }
        if (enrolments.findByCourse_IdAndStudent_IdAndEndDateIsNull(course.getId(), s.getId()).isPresent()) {
            return; // already enrolled (the kurum added the same student by hand): one open enrolment per course and student
        }
        CourseEnrolmentEntity e = new CourseEnrolmentEntity();
        e.setCourse(course);
        e.setStudent(s);
        e.setStartDate(today);
        e.setSource(StudentSource.APPLICATION);
        e.setApplication(a);
        enrolments.saveAndFlush(e);
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("courseId", course.getId());
        details.put("source", StudentSource.APPLICATION.name());
        record(actorAccountId, actorRole, providerId, s, ActivityActions.STUDENT_ENROLLED, details);
    }

    @Override
    @Transactional
    public void closeForEndedApplication(ApplicationEntity a, UUID actorAccountId, ActorRole actorRole) {
        enrolments.findByApplication_IdAndEndDateIsNull(a.getId()).ifPresent(e -> {
            LocalDate today = StudentRules.today(clock);
            e.setEndDate(today.isBefore(e.getStartDate()) ? e.getStartDate() : today);
            enrolments.saveAndFlush(e);
            Map<String, Object> details = new LinkedHashMap<>();
            details.put("courseId", e.getCourse().getId());
            details.put("reason", "APPLICATION_ENDED");
            record(actorAccountId, actorRole, e.getCourse().getProvider().getId(), e.getStudent(), ActivityActions.STUDENT_ENROLMENT_ENDED, details);
        });
    }

    @Override
    @Transactional
    public boolean openForAcceptedJoin(CourseEntity course, StudentEntity s, UUID actorAccountId, ActorRole actorRole, boolean keepDiscountedPrice) {
        if (enrolments.findByCourse_IdAndStudent_IdAndEndDateIsNull(course.getId(), s.getId()).isPresent()) {
            return false;
        }
        LocalDate today = StudentRules.today(clock);
        java.math.BigDecimal personal = keepDiscountedPrice ? DuesRules.keptDiscountedPrice(course, today) : null; // 409 NO_ACTIVE_DISCOUNT, nothing saved
        requireRoom(course);
        CourseEnrolmentEntity e = new CourseEnrolmentEntity();
        e.setCourse(course);
        e.setStudent(s);
        e.setStartDate(today);
        e.setSource(StudentSource.JOIN_CODE);
        e.setPersonalAmount(personal);
        enrolments.saveAndFlush(e);
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("courseId", course.getId());
        details.put("source", StudentSource.JOIN_CODE.name());
        if (keepDiscountedPrice) {
            details.put("keptDiscountedPrice", true);
        }
        record(actorAccountId, actorRole, course.getProvider().getId(), s, ActivityActions.STUDENT_ENROLLED, details);
        return true;
    }

    // ---------------------------------------------------------------- helpers

    private StudentEntity findExisting(UUID providerId, UUID accountId, ApplicationEntity a) {
        String first = Text.fold(a.getApplicantFirstName());
        String last = Text.fold(a.getApplicantLastName());
        return students.findByProvider_IdAndLinkedAccount_IdAndBirthDate(providerId, accountId, a.getApplicantBirthDate()).stream()
                .filter(x -> Text.fold(x.getFirstName()).equals(first) && Text.fold(x.getLastName()).equals(last))
                .findFirst().orElse(null);
    }

    /** The names, birth date, gender, grade and guardian block come from the application; the application itself is not changed. */
    private StudentEntity create(ApplicationEntity a, UUID actorAccountId, LocalDate today) {
        StudentEntity s = new StudentEntity();
        s.setProvider(a.getCourse().getProvider());
        s.setFirstName(a.getApplicantFirstName());
        s.setLastName(a.getApplicantLastName());
        s.setBirthDate(a.getApplicantBirthDate());
        s.setGender(a.getApplicantGender());
        s.setSchoolGrade(a.getApplicantGrade());
        s.setGuardianFirstName(a.getGuardianFirstName());
        s.setGuardianLastName(a.getGuardianLastName());
        s.setGuardianPhone(a.getGuardianPhone());
        s.setGuardianRelationship(a.getGuardianRelationship());
        if (StudentRules.ageOn(a.getApplicantBirthDate(), today) >= 18) {
            s.setStudentPhone(a.getApplicantPhone()); // the student's own phone only from 18
        }
        s.setStatus(StudentStatus.ACTIVE);
        s.setOrigin(StudentSource.APPLICATION);
        s.setLinkedAccount(a.getAccount());
        AccountEntity creator = actorAccountId == null ? null : accounts.getReferenceById(actorAccountId);
        s.setCreatedBy(creator);
        return students.saveAndFlush(s);
    }

    /** Same rule as the hand enrolment (doc 30): the open enrolments are the places taken; the course row is locked first. No capacity = no limit. */
    private void requireRoom(CourseEntity c) {
        if (c.getCapacity() == null) {
            return;
        }
        em.lock(c, LockModeType.PESSIMISTIC_WRITE);
        if (enrolments.countByCourse_IdAndEndDateIsNull(c.getId()) >= c.getCapacity()) {
            throw new ApiException(HttpStatus.CONFLICT, "COURSE_FULL", "This course has no free places (capacity " + c.getCapacity() + ").");
        }
    }

    private void record(UUID actorAccountId, ActorRole role, UUID providerId, StudentEntity s, String action, Map<String, Object> details) {
        UUID subject = s.getLinkedAccount() == null ? null : s.getLinkedAccount().getId();
        activity.record(actorAccountId, role, providerId, subject, action, ActivityActions.TARGET_STUDENT, s.getId(), details);
    }
}
