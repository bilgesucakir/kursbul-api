package com.kursbul.api.entity.attendance;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import java.io.Serializable;
import java.util.Objects;
import java.util.UUID;

/** Composite primary key of {@link AttendanceEntryEntity}: (session, student). */
@Embeddable
public class AttendanceEntryId implements Serializable {

    private static final long serialVersionUID = 1L;

    @Column(name = "session_id", nullable = false)
    private UUID sessionId;

    @Column(name = "student_id", nullable = false)
    private UUID studentId;

    public AttendanceEntryId() {
    }

    public AttendanceEntryId(UUID sessionId, UUID studentId) {
        this.sessionId = sessionId;
        this.studentId = studentId;
    }

    public UUID getSessionId() {
        return sessionId;
    }

    public UUID getStudentId() {
        return studentId;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof AttendanceEntryId other)) {
            return false;
        }
        return Objects.equals(sessionId, other.sessionId) && Objects.equals(studentId, other.studentId);
    }

    @Override
    public int hashCode() {
        return Objects.hash(sessionId, studentId);
    }
}
