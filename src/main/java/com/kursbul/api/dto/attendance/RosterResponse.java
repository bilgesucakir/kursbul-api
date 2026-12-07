package com.kursbul.api.dto.attendance;

import java.time.LocalDate;
import java.util.List;

/** The students with an enrolment open on {@code date} (the Turkish calendar day of the asked time), sorted by name. */
public record RosterResponse(LocalDate date, List<RosterStudentResponse> students) {
}
