package com.kursbul.api.entity.coursejoin.enums;

/** The states of a pending join (doc 31). PENDING is the only open one; the others are final. */
public enum CourseJoinStatus {
    PENDING,
    ACCEPTED,
    REJECTED,
    WITHDRAWN,
    EXPIRED
}
