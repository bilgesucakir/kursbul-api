package com.kursbul.api.dto.reference;

/** A branch category inside a course type (doc 12, section 5). */
public record BranchCategoryResponse(Integer id, String slug, String type, String nameTr, String nameEn, Short sortOrder) {
}
