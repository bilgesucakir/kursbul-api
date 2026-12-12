package com.kursbul.api.mail;

/**
 * Sends the emails of the auth flows. The implementation is chosen by configuration: SMTP when MAIL_HOST is set,
 * otherwise a logging sender on the {@code local} / {@code test} profiles. The mail provider is picked at deploy time.
 */
public interface EmailSender {

    /** Sends a one-time code. Throws a runtime exception when the mail could not be handed over. */
    void sendCode(CodeEmail email);

    /** Sends a manager invitation with the raw invitation token. Throws a runtime exception when the mail could not be handed over. */
    void sendProviderInvitation(ProviderInvitationEmail email);

    /** Sends a short application notice (doc 05, "Notifications for applications"). Throws a runtime exception when the mail could not be handed over. */
    void sendApplicationNotice(ApplicationNoticeEmail email);

    /** Sends the "your email was changed" notice to the OLD address (doc 13). Throws a runtime exception when the mail could not be handed over. */
    void sendEmailChanged(EmailChangedEmail email);

    /** Sends the monthly summary PDF as an attachment (doc 24). Throws a runtime exception when the mail could not be handed over. */
    void sendMonthlySummary(MonthlySummaryEmail email);

    /** Sends a monthly aidat payment reminder (doc 33 section 17). Throws a runtime exception when the mail could not be handed over. */
    void sendDuesReminder(DuesReminderEmail email);
}
