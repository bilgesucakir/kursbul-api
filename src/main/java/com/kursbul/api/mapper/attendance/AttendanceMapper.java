package com.kursbul.api.mapper.attendance;

import com.kursbul.api.dto.attendance.AttendanceEntryResponse;
import com.kursbul.api.dto.attendance.AttendanceResponse;
import com.kursbul.api.dto.attendance.AttendanceSummaryResponse;
import com.kursbul.api.dto.attendance.RosterStudentResponse;
import com.kursbul.api.dto.attendance.StudentAttendanceItem;
import com.kursbul.api.entity.attendance.AttendanceEntryEntity;
import com.kursbul.api.entity.attendance.AttendanceSessionEntity;
import com.kursbul.api.entity.student.StudentEntity;
import com.kursbul.api.entity.student.enums.StudentStatus;
import com.kursbul.api.util.attendance.AttendanceRules;
import java.time.ZonedDateTime;
import java.util.Comparator;
import java.util.List;
import org.springframework.stereotype.Component;

/** Entities to the yoklama DTOs (doc 32). Date and time are shown on the Turkish clock as well as the instant. */
@Component
public class AttendanceMapper {

    public RosterStudentResponse rosterStudent(StudentEntity s) {
        return new RosterStudentResponse(s.getId(), s.getFirstName(), s.getLastName(), s.getStatus() == StudentStatus.PASSIVE);
    }

    /** {@code studentPresent} is null unless the list was filtered by one student. */
    public AttendanceSummaryResponse summary(AttendanceSessionEntity s, int present, int total, Boolean studentPresent) {
        ZonedDateTime local = s.getHeldAt().atZone(AttendanceRules.ZONE);
        return new AttendanceSummaryResponse(s.getId(), s.getCourse().getId(), s.getHeldAt(), local.toLocalDate(), local.toLocalTime(), present,
                total - present, AttendanceRules.personName(s.getCreatedBy()), AttendanceRules.personName(s.getUpdatedBy()), s.getCreatedAt(),
                s.getUpdatedAt(), studentPresent);
    }

    /** One mark of a student for the student attendance list (the entry is loaded with its session and the session's course). */
    public StudentAttendanceItem studentItem(AttendanceEntryEntity e) {
        AttendanceSessionEntity s = e.getSession();
        ZonedDateTime local = s.getHeldAt().atZone(AttendanceRules.ZONE);
        return new StudentAttendanceItem(s.getId(), s.getCourse().getId(), s.getCourse().getName(), s.getHeldAt(), local.toLocalDate(),
                local.toLocalTime(), e.isPresent(), e.getNote());
    }

    /** The entries are sorted by name here. */
    public AttendanceResponse detail(AttendanceSessionEntity s, List<AttendanceEntryEntity> entries) {
        List<AttendanceEntryEntity> sorted = entries.stream()
                .sorted(Comparator.comparing(AttendanceEntryEntity::getStudent, AttendanceRules.BY_NAME)).toList();
        int present = (int) sorted.stream().filter(AttendanceEntryEntity::isPresent).count();
        ZonedDateTime local = s.getHeldAt().atZone(AttendanceRules.ZONE);
        List<AttendanceEntryResponse> rows = sorted.stream().map(e -> new AttendanceEntryResponse(e.getStudent().getId(),
                e.getStudent().getFirstName(), e.getStudent().getLastName(), e.getStudent().getStatus() == StudentStatus.PASSIVE, e.isPresent(),
                e.getNote())).toList();
        return new AttendanceResponse(s.getId(), s.getCourse().getId(), s.getVersion(), s.getHeldAt(), local.toLocalDate(), local.toLocalTime(),
                present, sorted.size() - present, AttendanceRules.personName(s.getCreatedBy()), AttendanceRules.personName(s.getUpdatedBy()),
                s.getCreatedAt(), s.getUpdatedAt(), rows);
    }
}
