package com.kursbul.api.support;

import com.kursbul.api.entity.account.enums.OneTimeCodePurpose;
import com.kursbul.api.mail.ApplicationNoticeEmail;
import com.kursbul.api.mail.CodeEmail;
import com.kursbul.api.mail.EmailChangedEmail;
import com.kursbul.api.mail.EmailSender;
import com.kursbul.api.mail.MonthlySummaryEmail;
import com.kursbul.api.mail.ProviderInvitationEmail;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;

/** Test EmailSender: keeps every email in memory so tests can read the codes. Nothing leaves the JVM. */
public class CapturingEmailSender implements EmailSender {

    private final List<CodeEmail> sent = new CopyOnWriteArrayList<>();
    private final List<EmailChangedEmail> emailChanged = new CopyOnWriteArrayList<>();

    @Override
    public void sendEmailChanged(EmailChangedEmail email) {
        emailChanged.add(email);
    }

    /** Every "your email was changed" notice sent to this address (the OLD address of the change), oldest first. */
    public List<EmailChangedEmail> emailChangedNotices(String email) {
        return emailChanged.stream().filter(e -> e.toEmail().equalsIgnoreCase(email)).toList();
    }

    /** The newest code mail of this purpose sent to this address (with its language), if any. */
    public Optional<CodeEmail> lastCodeEmail(String email, OneTimeCodePurpose purpose) {
        for (int i = sent.size() - 1; i >= 0; i--) {
            CodeEmail e = sent.get(i);
            if (e.toEmail().equalsIgnoreCase(email) && e.purpose() == purpose) {
                return Optional.of(e);
            }
        }
        return Optional.empty();
    }

    /** Every invitation mail sent to this address, oldest first. */
    public List<ProviderInvitationEmail> invitations(String email) {
        return invitations.stream().filter(e -> e.toEmail().equalsIgnoreCase(email)).toList();
    }

    @Override
    public void sendCode(CodeEmail email) {
        sent.add(email);
    }

    public Optional<String> lastCode(String email, OneTimeCodePurpose purpose) {
        for (int i = sent.size() - 1; i >= 0; i--) {
            CodeEmail e = sent.get(i);
            if (e.toEmail().equalsIgnoreCase(email) && e.purpose() == purpose) {
                return Optional.of(e.code());
            }
        }
        return Optional.empty();
    }

    private final List<ProviderInvitationEmail> invitations = new CopyOnWriteArrayList<>();

    @Override
    public void sendProviderInvitation(ProviderInvitationEmail email) {
        invitations.add(email);
    }

    /** The raw token of the last invitation sent to this address. */
    public Optional<String> lastInvitationToken(String email) {
        for (int i = invitations.size() - 1; i >= 0; i--) {
            if (invitations.get(i).toEmail().equalsIgnoreCase(email)) {
                return Optional.of(invitations.get(i).token());
            }
        }
        return Optional.empty();
    }

    public long invitationCount(String email) {
        return invitations.stream().filter(e -> e.toEmail().equalsIgnoreCase(email)).count();
    }

    public long count(String email, OneTimeCodePurpose purpose) {
        return sent.stream().filter(e -> e.toEmail().equalsIgnoreCase(email) && e.purpose() == purpose).count();
    }

    private final List<ApplicationNoticeEmail> notices = new CopyOnWriteArrayList<>();

    @Override
    public void sendApplicationNotice(ApplicationNoticeEmail email) {
        notices.add(email);
    }

    /** Every application notice sent to this address, oldest first. */
    public List<ApplicationNoticeEmail> notices(String email) {
        return notices.stream().filter(e -> e.toEmail().equalsIgnoreCase(email)).toList();
    }

    public long noticeCount(String email, ApplicationNoticeEmail.Kind kind) {
        return notices.stream().filter(e -> e.toEmail().equalsIgnoreCase(email) && e.kind() == kind).count();
    }

    private final List<MonthlySummaryEmail> summaries = new CopyOnWriteArrayList<>();
    private final java.util.Set<String> failingSummaryRecipients = java.util.concurrent.ConcurrentHashMap.newKeySet();

    @Override
    public void sendMonthlySummary(MonthlySummaryEmail email) {
        if (failingSummaryRecipients.contains(email.toEmail().toLowerCase())) {
            throw new IllegalStateException("simulated mail failure");
        }
        summaries.add(email);
    }

    /** Makes every monthly summary to this address fail until {@link #stopFailingSummaries}. */
    public void failSummariesTo(String email) {
        failingSummaryRecipients.add(email.toLowerCase());
    }

    public void stopFailingSummaries() {
        failingSummaryRecipients.clear();
    }

    /** Every monthly summary sent to this address for this month, oldest first. */
    public List<MonthlySummaryEmail> summaries(String email, java.time.YearMonth month) {
        return summaries.stream().filter(e -> e.toEmail().equalsIgnoreCase(email) && e.month().equals(month)).toList();
    }

    public List<MonthlySummaryEmail> summaries(String email) {
        return summaries.stream().filter(e -> e.toEmail().equalsIgnoreCase(email)).toList();
    }

    private final List<com.kursbul.api.mail.DuesReminderEmail> duesReminders = new CopyOnWriteArrayList<>();
    private final java.util.Set<String> failingDuesRecipients = java.util.concurrent.ConcurrentHashMap.newKeySet();

    @Override
    public void sendDuesReminder(com.kursbul.api.mail.DuesReminderEmail email) {
        if (failingDuesRecipients.contains(email.toEmail().toLowerCase())) {
            throw new IllegalStateException("simulated mail failure");
        }
        duesReminders.add(email);
    }

    /** Every dues reminder sent to this address, oldest first. */
    public List<com.kursbul.api.mail.DuesReminderEmail> duesReminders(String email) {
        return duesReminders.stream().filter(e -> e.toEmail().equalsIgnoreCase(email)).toList();
    }

    /** Makes every dues reminder to this address fail until {@link #stopFailingDuesReminders}. */
    public void failDuesRemindersTo(String email) {
        failingDuesRecipients.add(email.toLowerCase());
    }

    public void stopFailingDuesReminders() {
        failingDuesRecipients.clear();
    }
}
