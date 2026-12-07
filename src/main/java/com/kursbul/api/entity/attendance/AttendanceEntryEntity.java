package com.kursbul.api.entity.attendance;

import com.kursbul.api.entity.common.AbstractEntity;
import com.kursbul.api.entity.student.StudentEntity;
import jakarta.persistence.Column;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.MapsId;
import jakarta.persistence.Table;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

/** A student in one yoklama: came or not, with the kurum's optional note (doc 12, doc 32). PK (session_id, student_id). */
@Entity
@Table(name = "attendance_entry")
public class AttendanceEntryEntity extends AbstractEntity<AttendanceEntryId> {

    @EmbeddedId
    private AttendanceEntryId id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @MapsId("sessionId")
    @JoinColumn(name = "session_id")
    @OnDelete(action = OnDeleteAction.CASCADE)
    private AttendanceSessionEntity session;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @MapsId("studentId")
    @JoinColumn(name = "student_id")
    @OnDelete(action = OnDeleteAction.CASCADE)
    private StudentEntity student;

    @Column(name = "present", nullable = false)
    private boolean present;

    @Column(name = "note", length = 500)
    private String note;

    @Override
    public AttendanceEntryId getId() {
        return id;
    }

    public void setId(AttendanceEntryId id) {
        this.id = id;
    }

    public AttendanceSessionEntity getSession() {
        return session;
    }

    public void setSession(AttendanceSessionEntity session) {
        this.session = session;
    }

    public StudentEntity getStudent() {
        return student;
    }

    public void setStudent(StudentEntity student) {
        this.student = student;
    }

    public boolean isPresent() {
        return present;
    }

    public void setPresent(boolean present) {
        this.present = present;
    }

    public String getNote() {
        return note;
    }

    public void setNote(String note) {
        this.note = note;
    }
}
