package com.kursbul.api.mail;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * Development only: writes the code to the log instead of sending a mail. Active only on the {@code local} and
 * {@code test} profiles and only when no SMTP host is configured. Logs the account id, never the email address.
 */
@Component
@Profile({"local", "test"})
@ConditionalOnExpression("'${spring.mail.host:}'.trim().isEmpty()")
public class LoggingEmailSender implements EmailSender {

    private static final Logger log = LoggerFactory.getLogger(LoggingEmailSender.class);

    @Override
    public void sendCode(CodeEmail email) {
        String label = switch (email.purpose()) {
            case VERIFY_EMAIL -> "verification";
            case RESET_PASSWORD -> "password reset";
            case DELETE_ACCOUNT -> "account deletion";
            case DELETE_PROVIDER -> "provider deletion";
            case EMAIL_CHANGE_OLD -> "email change (current address)";
            case EMAIL_CHANGE_NEW -> "email change (new address)";
        };
        log.info("{} code for account {}: {}", label, email.accountId(), email.code());
    }

    @Override
    public void sendProviderInvitation(ProviderInvitationEmail email) {
        log.info("invitation for provider {}: {}", email.providerId(), email.token());
    }

    @Override
    public void sendApplicationNotice(ApplicationNoticeEmail email) {
        log.info("application notice {} for account {}", email.kind(), email.accountId());
    }

    @Override
    public void sendDuesReminder(DuesReminderEmail email) {
        log.info("dues reminder {} (account {})", email.kind(), email.accountId());
    }

    @Override
    public void sendEmailChanged(EmailChangedEmail email) {
        log.info("email changed notice for account {}", email.accountId());
    }

    @Override
    public void sendMonthlySummary(MonthlySummaryEmail email) {
        log.info("summary report for provider {}: {} bytes", email.providerId(), email.pdf().length);
    }
}
