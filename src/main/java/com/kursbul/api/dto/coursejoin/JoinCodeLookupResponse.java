package com.kursbul.api.dto.coursejoin;

import com.kursbul.api.entity.course.enums.CourseGender;
import com.kursbul.api.entity.course.enums.LessonFormat;
import com.kursbul.api.entity.reference.enums.CourseType;
import java.util.UUID;

/**
 * What a user sees before joining: the course and the kurum, and the fields the short form needs. {@code gender} is the gender rule of
 * a SPORTS course (null for other types); {@code genderRequired} = the form must send the student's gender; {@code gradeRequired}
 * = EDUCATION (the form must send the grade). Age is checked against {@code ageMin}/{@code ageMax}; under 18 needs the guardian block.
 */
public record JoinCodeLookupResponse(UUID courseId, String courseName, String providerName, CourseType courseType, LessonFormat lessonFormat,
                                     Short ageMin, Short ageMax, CourseGender gender, boolean genderRequired, boolean gradeRequired,
                                     Short gradeMin, Short gradeMax, boolean allGradeLevels) {
}
