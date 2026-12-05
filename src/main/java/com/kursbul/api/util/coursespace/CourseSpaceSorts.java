package com.kursbul.api.util.coursespace;

import org.springframework.data.domain.Sort;

/** The sort orders shared by the course space services. */
public final class CourseSpaceSorts {

    public static final Sort ANNOUNCEMENT_ORDER = Sort.by(Sort.Order.desc("pinned"), Sort.Order.desc("createdAt"), Sort.Order.desc("id"));
    public static final Sort UPCOMING_ORDER = Sort.by(Sort.Order.asc("startsAt"), Sort.Order.asc("id"));
    public static final Sort PAST_ORDER = Sort.by(Sort.Order.desc("startsAt"), Sort.Order.desc("id"));

    private CourseSpaceSorts() {
    }
}
