package com.kursbul.api.dto.course;

/** A branch or sub-branch of the reference data, as shown on a course. */
public record NamedRefResponse(Integer id, String slug, String nameTr, String nameEn) {
}
