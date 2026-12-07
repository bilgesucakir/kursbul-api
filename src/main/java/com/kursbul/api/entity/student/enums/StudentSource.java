package com.kursbul.api.entity.student.enums;

/**
 * Where a student or an enrolment came from (doc 30). APPLICATION = an accepted application; MANUAL = the kurum added it;
 * JOIN_CODE = a pending join accepted by the kurum (M6, doc 31).
 */
public enum StudentSource {
    APPLICATION,
    MANUAL,
    JOIN_CODE
}
