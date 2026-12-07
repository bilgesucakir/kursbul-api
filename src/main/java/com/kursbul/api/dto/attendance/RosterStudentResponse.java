package com.kursbul.api.dto.attendance;

import java.util.UUID;

/** A student to tick in a new yoklama; {@code passive} = the student is PASSIVE now (but was enrolled on that day). */
public record RosterStudentResponse(UUID id, String firstName, String lastName, boolean passive) {
}
