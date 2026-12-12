package com.kursbul.api.entity.common.enums;

public enum NotificationType {
    APPLICATION_STATUS,
    NEW_APPLICATION,
    TRYOUT_INVITE,
    NEW_MESSAGE,
    NEW_ANNOUNCEMENT,
    NEW_EVENT,
    NEW_COURSE_MATCH,
    /** Monthly aidat payment reminder of a kurum to the account linked to a student (V36, doc 33 section 17). */
    DUES_REMINDER
}
