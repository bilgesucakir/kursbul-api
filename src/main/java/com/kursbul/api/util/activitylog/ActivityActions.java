package com.kursbul.api.util.activitylog;

/**
 * Action names written to {@code activity_log.action} (doc 11). Plain strings, because later steps add their own
 * (course, application ...). Names only: the log never holds personal values.
 */
public final class ActivityActions {

    private ActivityActions() {
    }

    public static final String PROVIDER_CREATED = "PROVIDER_CREATED";
    public static final String PROVIDER_UPDATED = "PROVIDER_UPDATED";
    public static final String PROVIDER_DELETED = "PROVIDER_DELETED";
    public static final String LOCATION_CREATED = "LOCATION_CREATED";
    public static final String LOCATION_UPDATED = "LOCATION_UPDATED";
    public static final String LOCATION_DELETED = "LOCATION_DELETED";
    public static final String MEMBER_INVITED = "MEMBER_INVITED";
    public static final String INVITATION_REVOKED = "INVITATION_REVOKED";
    public static final String MEMBER_JOINED = "MEMBER_JOINED";
    public static final String MEMBER_ROLE_CHANGED = "MEMBER_ROLE_CHANGED";
    public static final String MEMBER_REMOVED = "MEMBER_REMOVED";
    public static final String MEMBER_LEFT = "MEMBER_LEFT";
    public static final String COURSE_CREATED = "COURSE_CREATED";
    public static final String COURSE_UPDATED = "COURSE_UPDATED";
    public static final String COURSE_PUBLISHED = "COURSE_PUBLISHED";
    public static final String COURSE_UNPUBLISHED = "COURSE_UNPUBLISHED";
    public static final String COURSE_ARCHIVED = "COURSE_ARCHIVED";
    public static final String COURSE_DELETED = "COURSE_DELETED";
    public static final String COURSE_DUPLICATED = "COURSE_DUPLICATED";
    /** The kurum changed the discount (İndirim) of a course; details: the names of the changed discount fields, never the values. */
    public static final String COURSE_DISCOUNT_CHANGED = "COURSE_DISCOUNT_CHANGED";

    public static final String APPLICATION_SUBMITTED = "APPLICATION_SUBMITTED";
    public static final String APPLICATION_STATUS_CHANGED = "APPLICATION_STATUS_CHANGED";
    /** The applicant withdrew the health data consent (docs/26). No health values in the details. */
    public static final String APPLICATION_HEALTH_CONSENT_WITHDRAWN = "APPLICATION_HEALTH_CONSENT_WITHDRAWN";

    // Students and enrolments (docs 29 and 30). The details hold ids, enum values and field names only, never a name, phone, email or note.
    public static final String STUDENT_CREATED = "STUDENT_CREATED";
    public static final String STUDENT_UPDATED = "STUDENT_UPDATED";
    public static final String STUDENT_STATUS_CHANGED = "STUDENT_STATUS_CHANGED";
    public static final String STUDENT_DELETED = "STUDENT_DELETED";
    public static final String STUDENT_ENROLLED = "STUDENT_ENROLLED";
    public static final String STUDENT_ENROLMENT_ENDED = "STUDENT_ENROLMENT_ENDED";
    public static final String STUDENT_ENROLMENT_UPDATED = "STUDENT_ENROLMENT_UPDATED";

    // Attendance, Yoklama (docs 29 and 32). Target ATTENDANCE_SESSION. Ids, counts and field names only: never a name or a note.
    public static final String ATTENDANCE_CREATED = "ATTENDANCE_CREATED";
    public static final String ATTENDANCE_UPDATED = "ATTENDANCE_UPDATED";
    public static final String ATTENDANCE_DELETED = "ATTENDANCE_DELETED";

    // Dues, Aidat takibi (docs 29 and 33). Target DUES_PAYMENT. Ids, enum values, dates and the money values of a correction (old and new amount
    // and paid-on date, so a dispute can be followed): never a student name, a note or a cancel reason.
    public static final String DUES_RECORDED = "DUES_RECORDED";
    public static final String DUES_CORRECTED = "DUES_CORRECTED";
    public static final String DUES_CANCELLED = "DUES_CANCELLED";
    // The monthly payment reminder of a course (V36, doc 33 section 17). Target COURSE. Details: the two days, or the reason of an automatic clear.
    public static final String DUES_REMINDER_SET = "DUES_REMINDER_SET";
    public static final String DUES_REMINDER_CLEARED = "DUES_REMINDER_CLEARED";
    public static final String DUES_WINDOW_SET = "DUES_WINDOW_SET";
    public static final String DUES_WINDOW_CLEARED = "DUES_WINDOW_CLEARED";

    // Equipment, Malzeme takibi (docs 29 and 34). Target EQUIPMENT_ITEM (PROVIDER for an import). Ids, counts, numbers, enum values and field names only:
    // never an item name, a student name or a note.
    public static final String EQUIPMENT_CREATED = "EQUIPMENT_CREATED";
    public static final String EQUIPMENT_UPDATED = "EQUIPMENT_UPDATED";
    public static final String EQUIPMENT_DELETED = "EQUIPMENT_DELETED";
    public static final String EQUIPMENT_QUANTITY_INCREASED = "EQUIPMENT_QUANTITY_INCREASED";
    public static final String EQUIPMENT_ADJUSTED = "EQUIPMENT_ADJUSTED";
    public static final String EQUIPMENT_GIVEN = "EQUIPMENT_GIVEN";
    public static final String EQUIPMENT_RETURNED = "EQUIPMENT_RETURNED";
    public static final String EQUIPMENT_IMPORTED = "EQUIPMENT_IMPORTED";

    // Course join codes and pending joins (docs 29 and 31). Ids, enum values and field names only: never a code, a name, a phone or a reason text.
    public static final String COURSE_JOIN_CODE_CREATED = "COURSE_JOIN_CODE_CREATED";
    public static final String COURSE_JOIN_CODE_UPDATED = "COURSE_JOIN_CODE_UPDATED";
    public static final String COURSE_JOIN_CODE_RENEWED = "COURSE_JOIN_CODE_RENEWED";
    public static final String COURSE_JOIN_SUBMITTED = "COURSE_JOIN_SUBMITTED";
    public static final String COURSE_JOIN_WITHDRAWN = "COURSE_JOIN_WITHDRAWN";
    public static final String COURSE_JOIN_ACCEPTED = "COURSE_JOIN_ACCEPTED";
    public static final String COURSE_JOIN_REJECTED = "COURSE_JOIN_REJECTED";
    public static final String COURSE_JOIN_EXPIRED = "COURSE_JOIN_EXPIRED";

    public static final String ANNOUNCEMENT_CREATED = "ANNOUNCEMENT_CREATED";
    public static final String ANNOUNCEMENT_UPDATED = "ANNOUNCEMENT_UPDATED";
    public static final String ANNOUNCEMENT_DELETED = "ANNOUNCEMENT_DELETED";
    public static final String EVENT_CREATED = "EVENT_CREATED";
    public static final String EVENT_UPDATED = "EVENT_UPDATED";
    public static final String EVENT_DELETED = "EVENT_DELETED";

    public static final String CONVERSATION_STARTED = "CONVERSATION_STARTED";
    public static final String MESSAGE_SENT = "MESSAGE_SENT";
    public static final String CONVERSATION_BLOCKED = "CONVERSATION_BLOCKED";
    public static final String CONVERSATION_UNBLOCKED = "CONVERSATION_UNBLOCKED";
    public static final String REPORT_CREATED = "REPORT_CREATED";

    // Exports (doc 24). The details hold counts and flags only, never a value from the file.
    public static final String EXPORT_APPLICANTS = "EXPORT_APPLICANTS";
    public static final String EXPORT_STATS = "EXPORT_STATS";
    public static final String EXPORT_SUMMARY = "EXPORT_SUMMARY";
    /** The yoklama Excel of one course and a date range (doc 32). Target COURSE; details: from, to, sessions, rowCount. */
    public static final String EXPORT_ATTENDANCE = "EXPORT_ATTENDANCE";
    /** The aidat Excel of a provider or one course and a date range (doc 33). Target COURSE (one course) or PROVIDER; details: from, to, rowCount. */
    public static final String EXPORT_DUES = "EXPORT_DUES";
    /** The equipment Excel (who holds what, stock list; doc 34). Target PROVIDER; details: openLoans, items. */
    public static final String EXPORT_EQUIPMENT = "EXPORT_EQUIPMENT";
    /** The monthly summary email job (doc 24). Actor role SYSTEM; the details hold the month and the number of owners mailed. */
    public static final String MONTHLY_SUMMARY_SENT = "MONTHLY_SUMMARY_SENT";

    /** The nightly KVKK clean-up (doc 07). Actor role SYSTEM; the details hold the counts of what was deleted, nothing else. */
    public static final String RETENTION_RUN = "RETENTION_RUN";

    // Provider membership (docs/27). The details hold plan codes, statuses and reasons only, never store ids or payloads.
    public static final String MEMBERSHIP_ATTACHED = "MEMBERSHIP_ATTACHED";
    /** A store notification changed the membership (actor role SYSTEM). */
    public static final String MEMBERSHIP_CHANGED = "MEMBERSHIP_CHANGED";
    /** The membership ended because the payer is no longer an owner of the provider (doc 09 Q58; actor role SYSTEM). */
    public static final String MEMBERSHIP_REVOKED = "MEMBERSHIP_REVOKED";

    public static final String ACCOUNT_EMAIL_CHANGED = "ACCOUNT_EMAIL_CHANGED";
    public static final String ACCOUNT_SESSION_REVOKED = "ACCOUNT_SESSION_REVOKED";
    /** "Download my data" (doc 17). The details hold counts per section, never a value. */
    public static final String ACCOUNT_DATA_EXPORTED = "ACCOUNT_DATA_EXPORTED";

    public static final String ACCOUNT_PROFILE_UPDATED = "ACCOUNT_PROFILE_UPDATED";
    public static final String ACCOUNT_INTERESTS_UPDATED = "ACCOUNT_INTERESTS_UPDATED";
    /** New versions of the terms and the privacy notice accepted after launch (docs/26). The details hold the two versions only. */
    public static final String ACCOUNT_LEGAL_ACCEPTED = "ACCOUNT_LEGAL_ACCEPTED";

    // Admin actions and views (doc 23). Every one has actor_role ADMIN.
    public static final String ADMIN_LOGIN = "ADMIN_LOGIN";
    public static final String ADMIN_REPORT_VIEWED = "ADMIN_REPORT_VIEWED";
    public static final String ADMIN_REPORT_RESOLVED = "ADMIN_REPORT_RESOLVED";
    public static final String ADMIN_REPORT_DISMISSED = "ADMIN_REPORT_DISMISSED";
    public static final String ADMIN_ACCOUNT_LOOKUP = "ADMIN_ACCOUNT_LOOKUP";
    public static final String ADMIN_ACCOUNT_VIEWED = "ADMIN_ACCOUNT_VIEWED";
    public static final String ADMIN_PROVIDER_VIEWED = "ADMIN_PROVIDER_VIEWED";
    public static final String ADMIN_PROVIDER_DEACTIVATED = "ADMIN_PROVIDER_DEACTIVATED";
    public static final String ADMIN_PROVIDER_ACTIVATED = "ADMIN_PROVIDER_ACTIVATED";
    public static final String ADMIN_ACCOUNT_SUSPENDED = "ADMIN_ACCOUNT_SUSPENDED";
    public static final String ADMIN_ACCOUNT_REACTIVATED = "ADMIN_ACCOUNT_REACTIVATED";
    public static final String ADMIN_COURSE_UNPUBLISHED = "ADMIN_COURSE_UNPUBLISHED";
    public static final String ADMIN_COURSE_HOLD_RELEASED = "ADMIN_COURSE_HOLD_RELEASED";
    public static final String ADMIN_MESSAGE_REMOVED = "ADMIN_MESSAGE_REMOVED";
    public static final String ADMIN_IMAGE_REMOVED = "ADMIN_IMAGE_REMOVED";
    /**
     * An admin edited an account, a provider, a location or a course (admin panel A7). The details hold the names of the changed fields
     * and the admin's note, never a value. Scoped to the provider for provider, location and course edits, so the team sees it.
     */
    public static final String ADMIN_EDITED = "ADMIN_EDITED";
    public static final String ADMIN_ACCOUNT_DELETED = "ADMIN_ACCOUNT_DELETED";
    public static final String ADMIN_PROVIDER_DELETED = "ADMIN_PROVIDER_DELETED";
    public static final String ADMIN_COURSE_DELETED = "ADMIN_COURSE_DELETED";
    /** An admin switched the plan of a running membership by hand (admin panel A3). The details hold the two plan codes and the note. */
    public static final String ADMIN_PLAN_CHANGED = "ADMIN_PLAN_CHANGED";
    /**
     * An admin turned a "Diğer" name into a branch or sub-branch of the fixed list (or mapped it onto an existing branch) and moved the
     * matching courses. Target BRANCH or SUB_BRANCH without a target id (their ids are integers); the details hold the ids, the type,
     * movedCourses and the admin's note, never the custom name.
     */
    public static final String ADMIN_BRANCH_ADDED = "ADMIN_BRANCH_ADDED";
    /** A page of the admin account list (A1) or the application list was served. The details hold the page and the non-text filters. */
    public static final String ADMIN_ACCOUNTS_LISTED = "ADMIN_ACCOUNTS_LISTED";
    public static final String ADMIN_APPLICATIONS_LISTED = "ADMIN_APPLICATIONS_LISTED";
    public static final String ADMIN_APPLICATION_VIEWED = "ADMIN_APPLICATION_VIEWED";

    // Sponsor promotions (doc 28). The details hold the status, the changed field names and the version, never a value.
    public static final String ADMIN_PROMOTION_CREATED = "ADMIN_PROMOTION_CREATED";
    public static final String ADMIN_PROMOTION_CHANGED = "ADMIN_PROMOTION_CHANGED";
    public static final String ADMIN_PROMOTION_ENDED = "ADMIN_PROMOTION_ENDED";
    public static final String ADMIN_PROMOTION_DELETED = "ADMIN_PROMOTION_DELETED";
    // Two-factor sign-in of an admin (docs 13 and 23). Actor and subject = the admin, ids only, never a secret or a code.
    public static final String ADMIN_2FA_ENROLMENT_STARTED = "ADMIN_2FA_ENROLMENT_STARTED";
    public static final String ADMIN_2FA_ENABLED = "ADMIN_2FA_ENABLED";
    /** A recovery code was used instead of a code from the app. The details hold how many are left. */
    public static final String ADMIN_2FA_RECOVERY_CODE_USED = "ADMIN_2FA_RECOVERY_CODE_USED";

    // Pictures (doc 25). The details hold ids, the kind and counts only.
    public static final String IMAGE_ADDED = "IMAGE_ADDED";
    public static final String IMAGE_REMOVED = "IMAGE_REMOVED";
    public static final String IMAGE_REORDERED = "IMAGE_REORDERED";

    public static final String TARGET_ACCOUNT = "ACCOUNT";
    public static final String TARGET_PROVIDER = "PROVIDER";
    public static final String TARGET_LOCATION = "LOCATION";
    public static final String TARGET_COURSE = "COURSE";
    public static final String TARGET_INVITATION = "PROVIDER_INVITATION";
    public static final String TARGET_MEMBER = "PROVIDER_MEMBER";
    public static final String TARGET_APPLICATION = "APPLICATION";
    public static final String TARGET_STUDENT = "STUDENT";
    public static final String TARGET_COURSE_JOIN = "COURSE_JOIN";
    public static final String TARGET_ATTENDANCE = "ATTENDANCE_SESSION";
    public static final String TARGET_DUES = "DUES_PAYMENT";
    public static final String TARGET_EQUIPMENT = "EQUIPMENT_ITEM";
    public static final String TARGET_ANNOUNCEMENT = "ANNOUNCEMENT";
    public static final String TARGET_EVENT = "COURSE_EVENT";
    public static final String TARGET_CONVERSATION = "CONVERSATION";
    public static final String TARGET_MESSAGE = "MESSAGE";
    public static final String TARGET_REPORT = "REPORT";
    public static final String TARGET_SESSION = "SESSION";
    public static final String TARGET_IMAGE = "IMAGE";
    public static final String TARGET_MEMBERSHIP = "PROVIDER_MEMBERSHIP";
    public static final String TARGET_PROMOTION = "PROMOTION";
    public static final String TARGET_BRANCH = "BRANCH";
    public static final String TARGET_SUB_BRANCH = "SUB_BRANCH";
}
