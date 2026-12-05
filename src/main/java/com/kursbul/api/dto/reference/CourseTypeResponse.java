package com.kursbul.api.dto.reference;

/** A course type with its labels, e.g. SPORTS / Spor / Sports. */
public record CourseTypeResponse(String type, String nameTr, String nameEn) {
}
