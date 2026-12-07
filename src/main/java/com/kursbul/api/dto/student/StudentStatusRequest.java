package com.kursbul.api.dto.student;

import com.kursbul.api.entity.student.enums.StudentStatus;
import jakarta.validation.constraints.NotNull;

/** {@code POST /students/{studentId}/status}: ACTIVE or PASSIVE (PASSIVE ends the open enrolments). */
public record StudentStatusRequest(@NotNull StudentStatus status) {
}
