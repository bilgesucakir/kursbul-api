package com.kursbul.api.mapper.coursejoin;

import com.kursbul.api.config.CourseJoinProperties;
import com.kursbul.api.dto.coursejoin.CourseJoinResponse;
import com.kursbul.api.dto.coursejoin.ProviderCourseJoinResponse;
import com.kursbul.api.dto.coursejoin.ProviderCourseJoinResponse.Guardian;
import com.kursbul.api.dto.coursejoin.ProviderCourseJoinResponse.SuggestedMatch;
import com.kursbul.api.entity.account.AccountEntity;
import com.kursbul.api.entity.coursejoin.CourseJoinEntity;
import com.kursbul.api.entity.coursejoin.enums.CourseJoinStatus;
import com.kursbul.api.util.student.StudentRules;
import java.time.Clock;
import java.util.List;
import org.springframework.stereotype.Component;

/** Entity to response for the course joins (doc 31). */
@Component
public class CourseJoinMapper {

    private final CourseJoinProperties props;
    private final Clock clock;

    public CourseJoinMapper(CourseJoinProperties props, Clock clock) {
        this.props = props;
        this.clock = clock;
    }

    /** The account's own view. {@code expiresAt} is when an unanswered join runs out; the reason is shown on REJECTED. */
    public CourseJoinResponse own(CourseJoinEntity j) {
        return new CourseJoinResponse(j.getId(), j.getCourse().getId(), j.getCourse().getName(), j.getCourse().getProvider().getName(), j.getStatus(),
                j.getStudentFirstName(), j.getStudentLastName(), j.getStudentBirthDate(), j.getRejectReason(), expiresAt(j), j.getCreatedAt(),
                j.getDecidedAt());
    }

    public ProviderCourseJoinResponse provider(CourseJoinEntity j, List<SuggestedMatch> matches) {
        AccountEntity a = j.getAccount();
        Guardian guardian = j.getGuardianFirstName() == null ? null
                : new Guardian(j.getGuardianFirstName(), j.getGuardianLastName(), j.getGuardianPhone(), j.getGuardianRelationship());
        return new ProviderCourseJoinResponse(j.getId(), j.getCourse().getId(), j.getCourse().getName(), j.getStatus(),
                (a.getFirstName() + " " + a.getLastName()).trim(), j.getStudentFirstName(), j.getStudentLastName(), j.getStudentBirthDate(),
                StudentRules.ageOn(j.getStudentBirthDate(), StudentRules.today(clock)), j.getStudentGender(), j.getStudentGrade(), guardian,
                j.getStudent() == null ? null : j.getStudent().getId(), j.getRejectReason(), j.getCreatedAt(), j.getDecidedAt(), expiresAt(j), matches);
    }

    private java.time.Instant expiresAt(CourseJoinEntity j) {
        return j.getStatus() == CourseJoinStatus.PENDING ? j.getCreatedAt().plus(props.pendingTtl()) : null;
    }
}
