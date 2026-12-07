package com.kursbul.api.util.student;

import static com.kursbul.api.util.application.ApplicationSupport.bad;

import com.kursbul.api.dto.student.StudentFields;
import com.kursbul.api.entity.course.CourseEntity;
import com.kursbul.api.entity.course.enums.CourseGender;
import com.kursbul.api.entity.reference.enums.CourseType;
import com.kursbul.api.entity.student.StudentEntity;
import com.kursbul.api.util.Text;
import com.kursbul.api.util.provider.ProviderRules;
import java.time.Clock;
import java.time.LocalDate;
import java.time.Period;
import java.time.ZoneId;

/**
 * The input rules of students and enrolments that bean validation cannot express (doc 30): the guardian under 18, the student's own
 * contact only from 18, and whether a student fits a course (age band, gender, grade: the same hard blocks as the application form, doc 03).
 */
public final class StudentRules {

    private static final ZoneId ISTANBUL = ZoneId.of("Europe/Istanbul");
    private static final LocalDate EARLIEST_BIRTH_DATE = LocalDate.of(1900, 1, 1);
    /** Dates the kurum types (start, end, first dues period) must be after this: it catches typing mistakes such as year 0026. */
    public static final LocalDate EARLIEST_DATE = LocalDate.of(2000, 1, 1);

    private StudentRules() {
    }

    /** The calendar day in Turkey (the day a kurum means by "today"). */
    public static LocalDate today(Clock clock) {
        return LocalDate.now(clock.withZone(ISTANBUL));
    }

    public static int ageOn(LocalDate birthDate, LocalDate day) {
        return Period.between(birthDate, day).getYears();
    }

    /**
     * Validates the form and copies it onto the student: birth date not in the future, a guardian (first and last name and a phone or an
     * email) under 18, the student's own phone and email only from 18, phones normalised to E.164. Never touches the flags or the source.
     */
    public static void apply(StudentEntity s, StudentFields f, LocalDate today) {
        if (f.birthDate().isBefore(EARLIEST_BIRTH_DATE) || f.birthDate().isAfter(today)) {
            throw bad("INVALID_BIRTH_DATE", "The birth date is not valid.");
        }
        boolean minor = ageOn(f.birthDate(), today) < 18;
        String guardianPhone = ProviderRules.normalizePhone(f.guardianPhone());
        String studentPhone = ProviderRules.normalizePhone(f.studentPhone());
        String guardianEmail = Text.trimToNull(f.guardianEmail());
        String studentEmail = Text.trimToNull(f.studentEmail());
        if (minor) {
            boolean complete = Text.trimToNull(f.guardianFirstName()) != null && Text.trimToNull(f.guardianLastName()) != null
                    && (guardianPhone != null || guardianEmail != null);
            if (!complete) {
                throw bad("GUARDIAN_REQUIRED", "A student under 18 needs the guardian's first and last name and a phone or an email.");
            }
            if (studentPhone != null || studentEmail != null) {
                throw bad("STUDENT_CONTACT_ADULT_ONLY", "The student's own phone and email are only for students aged 18 and over.");
            }
        }
        s.setFirstName(f.firstName());
        s.setLastName(f.lastName());
        s.setBirthDate(f.birthDate());
        s.setGender(f.gender());
        s.setSchoolGrade(f.schoolGrade() == null ? null : f.schoolGrade().shortValue());
        s.setGuardianFirstName(Text.trimToNull(f.guardianFirstName()));
        s.setGuardianLastName(Text.trimToNull(f.guardianLastName()));
        s.setGuardianPhone(guardianPhone);
        s.setGuardianEmail(guardianEmail);
        s.setGuardianRelationship(f.guardianRelationship());
        s.setStudentPhone(studentPhone);
        s.setStudentEmail(studentEmail);
        s.setNote(Text.trimToNull(f.note()));
    }

    /**
     * Age band, gender (SPORTS courses with a gender rule) and school grade (EDUCATION courses): a hard block, as on the application form
     * (400 {@code AGE_OUT_OF_RANGE}, {@code GENDER_REQUIRED}, {@code GENDER_MISMATCH}, {@code GRADE_REQUIRED}, {@code GRADE_OUT_OF_RANGE}).
     */
    public static void checkCourseFit(CourseEntity course, StudentEntity s, LocalDate today) {
        if (course.getType() == CourseType.EDUCATION) {
            if (s.getSchoolGrade() == null) {
                throw bad("GRADE_REQUIRED", "The school grade (1 to 12, 13 = university) is required for education courses.");
            }
            if (!Boolean.TRUE.equals(course.getAllGradeLevels()) && course.getGradeMin() != null && course.getGradeMax() != null
                    && (s.getSchoolGrade() < course.getGradeMin() || s.getSchoolGrade() > course.getGradeMax())) {
                throw bad("GRADE_OUT_OF_RANGE", "This course is for grades " + course.getGradeMin() + "-" + course.getGradeMax() + ".");
            }
            return;
        }
        int age = ageOn(s.getBirthDate(), today);
        Short min = course.getAgeMin();
        Short max = course.getAgeMax();
        if (min != null && age < min || max != null && age > max) {
            throw bad("AGE_OUT_OF_RANGE", "This course is for ages " + min + (max == null ? " and over." : "-" + max + "."));
        }
        if (course.getType() == CourseType.SPORTS && course.getGender() != null && course.getGender() != CourseGender.ALL) {
            if (s.getGender() == null) {
                throw bad("GENDER_REQUIRED", "This course is for " + (course.getGender() == CourseGender.MALE ? "boys and men" : "girls and women")
                        + " only: set the student's gender first.");
            }
            if (!course.getGender().name().equals(s.getGender().name())) {
                throw bad("GENDER_MISMATCH", "This course is for " + (course.getGender() == CourseGender.MALE ? "boys and men" : "girls and women") + " only.");
            }
        }
    }

    /** Is the date a believable one (not before 2000)? Used for the start, end and first dues period dates. */
    public static boolean believable(LocalDate date) {
        return date != null && !date.isBefore(EARLIEST_DATE);
    }
}
