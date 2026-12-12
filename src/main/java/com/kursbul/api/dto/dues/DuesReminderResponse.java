package com.kursbul.api.dto.dues;

/** The payment reminder setting of a course (doc 33 section 17): {@code enabled} false and both days null when it is off. */
public record DuesReminderResponse(boolean enabled, Integer startDay, Integer endDay) {

    public static DuesReminderResponse off() {
        return new DuesReminderResponse(false, null, null);
    }

    public static DuesReminderResponse of(Integer startDay, Integer endDay) {
        return startDay == null || endDay == null ? off() : new DuesReminderResponse(true, startDay, endDay);
    }
}
