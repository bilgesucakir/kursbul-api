package com.kursbul.api.service.notification;

import com.kursbul.api.job.CourseMatchDigestJob;
import java.time.LocalDate;

/**
 * The weekly "N new courses in your interested branches" digest ({@code NEW_COURSE_MATCH}, doc 06, doc 20): for every account that did not switch it off,
 * counts the public courses first published in the week before, in its interested branches (and its home district / city when set), and sends
 * one in-app notification plus a push when the count is above zero. Not scheduled here: {@link CourseMatchDigestJob} calls it; tests call
 * {@link #run(LocalDate)} with a fixed week.
 */
public interface CourseMatchDigestService {

    /**
     * What one run did. {@code accounts}: opted-in accounts with at least one matching course; {@code sent}: digests delivered; {@code skipped}:
     * already sent for this week (a rerun or another instance); {@code failed}: errors.
     */
    record Result(LocalDate weekStart, int accounts, int sent, int skipped, int failed) {
    }

    /** Runs for the current week in Europe/Istanbul (the injected clock). */
    Result runThisWeek();

    /** Runs for the week that starts on the Monday of {@code day}. */
    Result run(LocalDate day);
}
