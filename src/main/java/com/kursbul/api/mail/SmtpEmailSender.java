package com.kursbul.api.mail;

import com.kursbul.api.config.MailProperties;
import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.mail.MailPreparationException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Component;

/** Sends through SMTP. Active when MAIL_HOST (spring.mail.host) is set. The provider is chosen at deploy time. */
@Component
@ConditionalOnExpression("!'${spring.mail.host:}'.trim().isEmpty()")
public class SmtpEmailSender implements EmailSender {

    private final JavaMailSender mailSender;
    private final MailProperties props;

    public SmtpEmailSender(JavaMailSender mailSender, MailProperties props) {
        this.mailSender = mailSender;
        this.props = props;
    }

    @Override
    public void sendCode(CodeEmail email) {
        SimpleMailMessage message = new SimpleMailMessage();
        message.setFrom(props.from());
        message.setTo(email.toEmail());
        message.setSubject(EmailTemplates.subject(email.purpose(), email.language()));
        message.setText(EmailTemplates.body(email.purpose(), email.code(), email.language()));
        mailSender.send(message);
    }

    @Override
    public void sendProviderInvitation(ProviderInvitationEmail email) {
        SimpleMailMessage message = new SimpleMailMessage();
        message.setFrom(props.from());
        message.setTo(email.toEmail());
        message.setSubject(EmailTemplates.invitationSubject(email.language()));
        message.setText(EmailTemplates.invitationBody(email));
        mailSender.send(message);
    }

    @Override
    public void sendApplicationNotice(ApplicationNoticeEmail email) {
        SimpleMailMessage message = new SimpleMailMessage();
        message.setFrom(props.from());
        message.setTo(email.toEmail());
        message.setSubject(EmailTemplates.applicationSubject(email));
        message.setText(EmailTemplates.applicationBody(email));
        mailSender.send(message);
    }

    @Override
    public void sendDuesReminder(DuesReminderEmail email) {
        SimpleMailMessage message = new SimpleMailMessage();
        message.setFrom(props.from());
        message.setTo(email.toEmail());
        message.setSubject(EmailTemplates.duesReminderSubject(email));
        message.setText(EmailTemplates.duesReminderBody(email));
        mailSender.send(message);
    }

    @Override
    public void sendEmailChanged(EmailChangedEmail email) {
        SimpleMailMessage message = new SimpleMailMessage();
        message.setFrom(props.from());
        message.setTo(email.toEmail());
        message.setSubject(EmailTemplates.emailChangedSubject(email.language()));
        message.setText(EmailTemplates.emailChangedBody(email));
        mailSender.send(message);
    }

    @Override
    public void sendMonthlySummary(MonthlySummaryEmail email) {
        MimeMessage message = mailSender.createMimeMessage();
        try {
            MimeMessageHelper helper = new MimeMessageHelper(message, true, "UTF-8");
            helper.setFrom(props.from());
            helper.setTo(email.toEmail());
            helper.setSubject(EmailTemplates.monthlySummarySubject(email.month(), email.language()));
            helper.setText(EmailTemplates.monthlySummaryBody(email.month(), email.language()));
            helper.addAttachment(email.fileName(), new ByteArrayResource(email.pdf()), MonthlySummaryEmail.PDF_CONTENT_TYPE);
        } catch (MessagingException e) {
            throw new MailPreparationException("The summary mail could not be built", e);
        }
        mailSender.send(message);
    }
}
