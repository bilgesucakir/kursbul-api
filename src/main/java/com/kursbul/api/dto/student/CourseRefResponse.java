package com.kursbul.api.dto.student;

import java.util.UUID;

/** A course by id and name (the open courses of a student row). */
public record CourseRefResponse(UUID id, String name) {
}
