package com.kursbul.api.mail;

import com.kursbul.api.entity.account.enums.AccountLanguage;
import com.kursbul.api.entity.dues.enums.DuesReminderKind;
import java.util.UUID;

/**
 * A monthly aidat payment reminder (doc 33 section 17). {@code accountId} is the linked account of the student, or null when the mail goes to an address the
 * kurum entered (then the text says why the mail was sent and the language is Turkish). {@code startDay} and {@code endDay} are the days the kurum
 * set; {@code dueDay} is the last day of the period in this month (the end day clamped to the month), the day a LAST reminder is sent. Carries no
 * student name. {@code toEmail} is used only to deliver; it is never logged.
 */
public record DuesReminderEmail(UUID accountId, String toEmail, DuesReminderKind kind, String courseName, String providerName, int startDay, int endDay,
                                int dueDay, AccountLanguage language) {

    @Override
    public String toString() {
        return "DuesReminderEmail[accountId=" + accountId + ", kind=" + kind + "]";
    }
}
