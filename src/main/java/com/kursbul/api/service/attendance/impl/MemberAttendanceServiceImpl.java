package com.kursbul.api.service.attendance.impl;

import com.kursbul.api.dto.attendance.AttendanceCounts;
import com.kursbul.api.dto.attendance.MemberAttendanceResponse;
import com.kursbul.api.entity.attendance.AttendanceEntryEntity;
import com.kursbul.api.entity.course.CourseEntity;
import com.kursbul.api.entity.student.CourseEnrolmentEntity;
import com.kursbul.api.entity.student.StudentEntity;
import com.kursbul.api.exception.ApiException;
import com.kursbul.api.repository.attendance.AttendanceEntryRepository;
import com.kursbul.api.repository.course.CourseRepository;
import com.kursbul.api.service.attendance.MemberAttendanceService;
import com.kursbul.api.service.coursespace.support.CourseMembership;
import com.kursbul.api.util.attendance.AttendanceRules;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** The member side of the yoklama (doc 20, doc 32), read only. It reads through the same queries as the kurum's student attendance list. */
@Service
public class MemberAttendanceServiceImpl implements MemberAttendanceService {

    private static final Instant FROM = AttendanceRules.startOfDay(AttendanceRules.EARLIEST_DAY);
    private static final Instant TO = Instant.parse("2200-01-01T00:00:00Z");

    private final CourseMembership membership;
    private final CourseRepository courses;
    private final AttendanceEntryRepository entries;

    public MemberAttendanceServiceImpl(CourseMembership membership, CourseRepository courses, AttendanceEntryRepository entries) {
        this.membership = membership;
        this.courses = courses;
        this.entries = entries;
    }

    @Override
    @Transactional(readOnly = true)
    public MemberAttendanceResponse attendance(UUID accountId, UUID courseId, int size) {
        List<CourseEnrolmentEntity> own = membership.ownEnrolments(accountId, courseId);
        CourseEntity course = courses.findById(courseId).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "COURSE_NOT_FOUND", "Course not found."));
        PageRequest paging = PageRequest.of(0, size, Sort.by(Sort.Order.desc("session.heldAt"), Sort.Order.desc("session.id")));
        List<MemberAttendanceResponse.Student> students = new ArrayList<>();
        for (CourseEnrolmentEntity e : own) {
            StudentEntity s = e.getStudent();
            List<Object[]> rows = entries.countsOfStudentInCourse(s.getId(), courseId, FROM, TO);
            long total = rows.isEmpty() ? 0 : ((Number) rows.get(0)[0]).longValue();
            long present = rows.isEmpty() ? 0 : ((Number) rows.get(0)[1]).longValue();
            List<MemberAttendanceResponse.Session> sessions = entries.findPageOfStudentInCourse(s.getId(), courseId, FROM, TO, paging).getContent().stream()
                    .map(MemberAttendanceServiceImpl::session).toList();
            students.add(new MemberAttendanceResponse.Student(s.getId(), s.getFirstName(), s.getLastName(), new AttendanceCounts(total, present, total - present),
                    sessions));
        }
        return new MemberAttendanceResponse(courseId, course.getName(), students);
    }

    private static MemberAttendanceResponse.Session session(AttendanceEntryEntity e) {
        Instant at = e.getSession().getHeldAt();
        ZonedDateTime local = at.atZone(AttendanceRules.ZONE);
        return new MemberAttendanceResponse.Session(e.getSession().getId(), at, local.toLocalDate(), local.toLocalTime(), e.isPresent());
    }
}
