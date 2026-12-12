package com.kursbul.api.service.dues.support;

import com.kursbul.api.entity.account.AccountEntity;
import com.kursbul.api.entity.account.enums.AccountLanguage;
import com.kursbul.api.entity.account.enums.AccountStatus;
import com.kursbul.api.entity.common.enums.NotificationChannel;
import com.kursbul.api.entity.common.enums.NotificationType;
import com.kursbul.api.entity.dues.enums.DuesReminderKind;
import com.kursbul.api.entity.notification.NotificationEntity;
import com.kursbul.api.mail.DuesReminderEmail;
import com.kursbul.api.mail.EmailSender;
import com.kursbul.api.repository.dues.DuesReminderSentRepository;
import com.kursbul.api.repository.notification.NotificationRepository;
import com.kursbul.api.service.notification.support.NotificationPreferences;
import com.kursbul.api.util.dues.DuesReminderRules;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Delivers ONE dues reminder (doc 33 section 17), in its own transaction, so one failing student never stops the others. The steps: find who is reached
 * (nobody means nothing is claimed), claim the reminder in {@code dues_reminder_sent} (a conflict means it was sent before), write the in-app row for a
 * linked account and send the email after the commit. A linked account gets the in-app row always and the email when its {@code EMAIL} switch for
 * {@link NotificationType#DUES_REMINDER} is on; a student without an account gets an email to the address the kurum entered. A mail that cannot be
 * sent is logged without any address and never fails the reminder.
 */
@Component
public class DuesReminderNotifier {

    private static final Logger log = LoggerFactory.getLogger(DuesReminderNotifier.class);

    /** What happened to one candidate. */
    public enum Outcome {
        /** Claimed and delivered (in-app and / or email). */
        SENT,
        /** The same reminder was claimed before (a rerun or another instance). */
        ALREADY_SENT,
        /** No account and no email address, or the linked account is not active: nothing was claimed. */
        NO_RECIPIENT
    }

    /** One student of one open enrolment, with everything the reminder needs (no entities, so it can leave the loading transaction). */
    public record Candidate(UUID enrolmentId, UUID courseId, String courseName, UUID providerId, String providerName, LocalDate periodStart, int startDay,
                            int endDay, int dueDay, DuesReminderKind kind, AccountEntity linkedAccount, String studentAddress) {
    }

    private final DuesReminderSentRepository sent;
    private final NotificationRepository notifications;
    private final NotificationPreferences preferences;
    private final EmailSender emailSender;
    private final Clock clock;

    public DuesReminderNotifier(DuesReminderSentRepository sent, NotificationRepository notifications, NotificationPreferences preferences,
                                EmailSender emailSender, Clock clock) {
        this.sent = sent;
        this.notifications = notifications;
        this.preferences = preferences;
        this.emailSender = emailSender;
        this.clock = clock;
    }

    @Transactional
    public Outcome deliver(Candidate c) {
        AccountEntity account = c.linkedAccount();
        if (account != null && account.getStatus() != AccountStatus.ACTIVE) {
            return Outcome.NO_RECIPIENT;
        }
        if (account == null && c.studentAddress() == null) {
            return Outcome.NO_RECIPIENT;
        }
        if (sent.claim(c.enrolmentId(), c.periodStart(), c.kind().name(), clock.instant()) == 0) {
            return Outcome.ALREADY_SENT;
        }
        if (account != null) {
            NotificationEntity n = new NotificationEntity();
            n.setAccount(account);
            n.setType(NotificationType.DUES_REMINDER);
            n.setPayload(payload(c));
            notifications.save(n);
            if (preferences.isEnabled(account.getId(), NotificationType.DUES_REMINDER, NotificationChannel.EMAIL)) {
                mail(new DuesReminderEmail(account.getId(), account.getEmail(), c.kind(), c.courseName(), c.providerName(), c.startDay(), c.endDay(),
                        c.dueDay(), account.getLanguage()));
            }
        } else {
            mail(new DuesReminderEmail(null, c.studentAddress(), c.kind(), c.courseName(), c.providerName(), c.startDay(), c.endDay(), c.dueDay(),
                    AccountLanguage.TR));
        }
        return Outcome.SENT;
    }

    /**
     * The data of the in-app row (ids, names of the course and the kurum, the days, no student): {@code kind} FIRST or LAST, {@code courseId},
     * {@code courseName}, {@code providerId}, {@code providerName}, {@code periodStart} (first day of the month), {@code startDay}, {@code endDay}
     * (as the kurum set them) and {@code dueDay} (the last day of the period in this month).
     */
    static Map<String, Object> payload(Candidate c) {
        Map<String, Object> p = new LinkedHashMap<>();
        p.put("kind", c.kind().name());
        p.put("courseId", c.courseId().toString());
        p.put("courseName", c.courseName());
        p.put("providerId", c.providerId().toString());
        p.put("providerName", c.providerName());
        p.put("periodStart", c.periodStart().toString());
        p.put("startDay", c.startDay());
        p.put("endDay", c.endDay());
        p.put("dueDay", c.dueDay());
        return p;
    }

    /** Builds the candidate of an enrolment's student for {@code today} (clamps the days to the month). */
    public static Candidate candidate(UUID enrolmentId, UUID courseId, String courseName, UUID providerId, String providerName, LocalDate today,
                                      int startDay, int endDay, DuesReminderKind kind, AccountEntity linkedAccount, String studentAddress) {
        YearMonth month = YearMonth.from(today);
        return new Candidate(enrolmentId, courseId, courseName, providerId, providerName, month.atDay(1), startDay, endDay,
                DuesReminderRules.clamp(endDay, month), kind, linkedAccount, studentAddress);
    }

    private void mail(DuesReminderEmail email) {
        Runnable send = () -> {
            try {
                emailSender.sendDuesReminder(email);
            } catch (RuntimeException e) {
                // No address and no message text in the log: the kind and the account id (if any) are enough to find it.
                log.warn("dues reminder email {} (account {}) could not be sent ({})", email.kind(), email.accountId(), e.getClass().getSimpleName());
            }
        };
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    send.run();
                }
            });
        } else {
            send.run();
        }
    }
}
