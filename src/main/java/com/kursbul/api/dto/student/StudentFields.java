package com.kursbul.api.dto.student;

import com.kursbul.api.entity.application.enums.GuardianRelationship;
import com.kursbul.api.entity.common.enums.Gender;
import java.time.LocalDate;

/** The fields a kurum can write on a student (doc 30), shared by the create and the update request. No health data, no flags. */
public interface StudentFields {

    String firstName();

    String lastName();

    LocalDate birthDate();

    Gender gender();

    Integer schoolGrade();

    String guardianFirstName();

    String guardianLastName();

    String guardianPhone();

    String guardianEmail();

    GuardianRelationship guardianRelationship();

    String studentPhone();

    String studentEmail();

    String note();
}
