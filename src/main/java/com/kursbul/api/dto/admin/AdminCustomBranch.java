package com.kursbul.api.dto.admin;

import com.kursbul.api.entity.reference.enums.CourseType;

/**
 * A branch name providers typed as "Diğer" ({@code course.custom_branch_name}), grouped per course type (admin panel 3.9). Names that
 * differ only in case or surrounding spaces are one group; {@code name} is one of its spellings. Counts of courses of every status and of
 * the published ones.
 */
public record AdminCustomBranch(String name, CourseType type, long courseCount, long publishedCount) {
}
