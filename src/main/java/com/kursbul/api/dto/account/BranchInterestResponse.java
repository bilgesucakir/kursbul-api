package com.kursbul.api.dto.account;

import com.kursbul.api.entity.reference.enums.CourseType;

/** A branch the account is interested in. */
public record BranchInterestResponse(Integer id, String slug, String nameTr, String nameEn, CourseType type) {
}
