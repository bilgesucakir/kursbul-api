package com.kursbul.api.util.reference;

import com.kursbul.api.entity.reference.enums.CourseType;
import com.kursbul.api.exception.ApiException;
import org.springframework.http.HttpStatus;

/** Static helpers for reference-data requests. */
public final class ReferenceSupport {

    private ReferenceSupport() {
    }

    /** Parses the optional {@code type} query value; null or blank means "no filter". */
    public static CourseType parseCourseType(String type) {
        if (type == null || type.isBlank()) {
            return null;
        }
        try {
            return CourseType.valueOf(type.trim());
        } catch (IllegalArgumentException e) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_COURSE_TYPE", "The course type is not valid.");
        }
    }
}
