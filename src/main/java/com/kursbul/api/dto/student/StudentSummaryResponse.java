package com.kursbul.api.dto.student;

import com.kursbul.api.entity.student.enums.StudentSource;
import com.kursbul.api.entity.student.enums.StudentStatus;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** A row of the student list (doc 30): who, how old, where from, and the open courses. */
public record StudentSummaryResponse(UUID id, String firstName, String lastName, LocalDate birthDate, int age, StudentStatus status,
                                     StudentSource source, boolean appliedViaApp, boolean linkedToAccount, List<CourseRefResponse> openCourses,
                                     Instant createdAt) {
}
