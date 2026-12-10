package com.kursbul.api.mapper.student;

import com.kursbul.api.dto.student.CourseRefResponse;
import com.kursbul.api.dto.student.EnrolmentResponse;
import com.kursbul.api.dto.student.StudentResponse;
import com.kursbul.api.dto.student.StudentSummaryResponse;
import com.kursbul.api.entity.course.CourseEntity;
import com.kursbul.api.entity.student.CourseEnrolmentEntity;
import com.kursbul.api.entity.student.StudentEntity;
import com.kursbul.api.util.course.CourseRules;
import com.kursbul.api.util.student.StudentRules;
import java.time.Clock;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import org.springframework.stereotype.Component;

/** Entities to the student DTOs (doc 30). The linked account is only shown as a yes / no. */
@Component
public class StudentMapper {

    private final Clock clock;

    public StudentMapper(Clock clock) {
        this.clock = clock;
    }

    public StudentSummaryResponse summary(StudentEntity s, List<CourseEnrolmentEntity> openEnrolments) {
        List<CourseRefResponse> open = openEnrolments.stream()
                .map(e -> new CourseRefResponse(e.getCourse().getId(), e.getCourse().getName())).toList();
        return new StudentSummaryResponse(s.getId(), s.getFirstName(), s.getLastName(), s.getBirthDate(), age(s), s.getStatus(), s.getSource(),
                s.isAppliedViaApp(), s.getLinkedAccount() != null, open, s.getCreatedAt());
    }

    /** All enrolments, the open ones first, then the ended ones; newest start first inside each group. */
    public StudentResponse detail(StudentEntity s, List<CourseEnrolmentEntity> enrolments) {
        List<EnrolmentResponse> rows = enrolments.stream()
                .sorted(Comparator.comparing((CourseEnrolmentEntity e) -> !e.isOpen())
                        .thenComparing(CourseEnrolmentEntity::getStartDate, Comparator.reverseOrder())
                        .thenComparing(CourseEnrolmentEntity::getId))
                .map(this::enrolment).toList();
        return new StudentResponse(s.getId(), s.getVersion(), s.getFirstName(), s.getLastName(), s.getBirthDate(), age(s), s.getGender(),
                s.getSchoolGrade() == null ? null : s.getSchoolGrade().intValue(), s.getGuardianFirstName(), s.getGuardianLastName(),
                s.getGuardianPhone(), s.getGuardianEmail(), s.getGuardianRelationship(), s.getStudentPhone(), s.getStudentEmail(), s.getNote(),
                s.getStatus(), s.isAppliedViaApp(), s.getSource(), s.getLinkedAccount() != null, rows, s.getCreatedAt(), s.getUpdatedAt());
    }

    public EnrolmentResponse enrolment(CourseEnrolmentEntity e) {
        CourseEntity c = e.getCourse();
        return new EnrolmentResponse(e.getId(), e.getCourse().getId(), e.getCourse().getName(), e.getStartDate(), e.getEndDate(), e.isOpen(),
                e.getSource(), e.getApplication() == null ? null : e.getApplication().getId(), e.getFirstDuesPeriodStart(), e.getPersonalAmount(), e.getCreatedAt(),
                Boolean.TRUE.equals(c.getFree()), c.getPriceAmount(), c.getCurrency(), c.getBillingPeriod(),
                CourseRules.discountedPrice(c.getDiscountType(), c.getDiscountValue(), c.getPriceAmount()),
                CourseRules.isDiscountActive(c.getDiscountType(), c.getDiscountEndsAt(), StudentRules.today(clock)));
    }

    private int age(StudentEntity s) {
        LocalDate today = StudentRules.today(clock);
        return StudentRules.ageOn(s.getBirthDate(), today);
    }
}
