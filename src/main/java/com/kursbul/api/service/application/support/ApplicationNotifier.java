package com.kursbul.api.service.application.support;

import com.kursbul.api.entity.account.AccountEntity;
import com.kursbul.api.entity.account.enums.AccountStatus;
import com.kursbul.api.entity.application.ApplicationEntity;
import com.kursbul.api.entity.application.enums.ApplicationStatus;
import com.kursbul.api.entity.common.enums.NotificationChannel;
import com.kursbul.api.entity.common.enums.NotificationType;
import com.kursbul.api.entity.notification.NotificationEntity;
import com.kursbul.api.entity.provider.ProviderMemberEntity;
import com.kursbul.api.mail.ApplicationNoticeEmail;
import com.kursbul.api.mail.ApplicationNoticeEmail.Kind;
import com.kursbul.api.mail.EmailSender;
import com.kursbul.api.repository.account.AccountRepository;
import com.kursbul.api.repository.notification.NotificationRepository;
import com.kursbul.api.repository.provider.ProviderMemberRepository;
import com.kursbul.api.service.notification.support.NotificationPreferences;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * The notifications of doc 05 ("Notifications for applications"). Push does not exist yet, so each event becomes an
 * in-app {@code notification} row (written in the caller's transaction, payload = ids and the new status, nothing
 * personal) and, where the doc says email, a short email that is sent after the transaction committed. A mail that
 * cannot be sent is logged without any address and never fails the request. Emails never carry health data, names or
 * free text of the provider.
 */
@Component
public class ApplicationNotifier {

    private static final Logger log = LoggerFactory.getLogger(ApplicationNotifier.class);

    private final NotificationRepository notifications;
    private final ProviderMemberRepository members;
    private final AccountRepository accounts;
    private final EmailSender emailSender;
    private final NotificationPreferences preferences;

    public ApplicationNotifier(NotificationRepository notifications, ProviderMemberRepository members, AccountRepository accounts,
                               EmailSender emailSender, NotificationPreferences preferences) {
        this.notifications = notifications;
        this.members = members;
        this.accounts = accounts;
        this.emailSender = emailSender;
        this.preferences = preferences;
    }

    /** New application: the applicant gets a confirmation (in-app + email), the provider's managers a "new application" (in-app + email). */
    public void submitted(ApplicationEntity a, UUID providerId) {
        toApplicant(a, NotificationType.APPLICATION_STATUS, Kind.SUBMITTED, null, null);
        for (AccountEntity manager : managers(providerId)) {
            inApp(manager, NotificationType.NEW_APPLICATION, payload(a, providerId, ApplicationStatus.SUBMITTED));
            mail(new ApplicationNoticeEmail(manager.getId(), manager.getEmail(), Kind.NEW_APPLICATION, a.getCourseNameSnapshot(), null, null, manager.getLanguage()));
        }
    }

    /** Status changed by the provider (in review, accepted, rejected, removed): in-app + email to the applying account. */
    public void statusChanged(ApplicationEntity a) {
        Kind kind = switch (a.getStatus()) {
            case IN_REVIEW -> Kind.IN_REVIEW;
            case ACCEPTED -> Kind.ACCEPTED;
            case REJECTED -> Kind.REJECTED;
            case REMOVED -> Kind.REMOVED;
            default -> null;
        };
        if (kind != null) {
            toApplicant(a, NotificationType.APPLICATION_STATUS, kind, null, null);
        }
    }

    /** Invited to the tryout: in-app + email with the date and place. */
    public void tryoutInvited(ApplicationEntity a) {
        toApplicant(a, NotificationType.TRYOUT_INVITE, Kind.TRYOUT_INVITE, a.getTryoutAt() == null ? null : a.getTryoutAt(), a.getTryoutPlace());
    }

    /** The user withdrew or left: the provider's managers get an in-app notification (no email, doc 05). */
    public void endedByApplicant(ApplicationEntity a, UUID providerId) {
        for (AccountEntity manager : managers(providerId)) {
            inApp(manager, NotificationType.APPLICATION_STATUS, payload(a, providerId, a.getStatus()));
        }
    }

    /**
     * The applicant withdrew the health data consent (docs/26): the provider's managers get a short in-app note. The payload
     * holds ids and {@code status: HEALTH_CONSENT_WITHDRAWN} only, nothing about the health data. No email.
     */
    public void healthConsentWithdrawn(ApplicationEntity a, UUID providerId) {
        Map<String, Object> p = new LinkedHashMap<>();
        p.put("applicationId", a.getId().toString());
        if (a.getCourse() != null) {
            p.put("courseId", a.getCourse().getId().toString());
        }
        p.put("providerId", providerId.toString());
        p.put("status", "HEALTH_CONSENT_WITHDRAWN");
        for (AccountEntity manager : managers(providerId)) {
            inApp(manager, NotificationType.APPLICATION_STATUS, p);
        }
    }

    /** The provider was deleted together with its applications (doc 07): an in-app note for each affected account. */
    public void providerDeleted(UUID accountId) {
        NotificationEntity n = new NotificationEntity();
        n.setAccount(accounts.getReferenceById(accountId));
        n.setType(NotificationType.APPLICATION_STATUS);
        n.setPayload(Map.of("status", "COURSE_UNAVAILABLE"));
        notifications.save(n);
    }

    // ---------------------------------------------------------------- helpers

    private void toApplicant(ApplicationEntity a, NotificationType type, Kind kind, java.time.Instant tryoutAt, String tryoutPlace) {
        AccountEntity account = a.getAccount();
        UUID providerId = a.getCourse() == null ? null : a.getCourse().getProvider().getId();
        inApp(account, type, payload(a, providerId, a.getStatus()));
        mail(new ApplicationNoticeEmail(account.getId(), account.getEmail(), kind, a.getCourseNameSnapshot(), tryoutAt, tryoutPlace, account.getLanguage()));
    }

    private List<AccountEntity> managers(UUID providerId) {
        return members.findAllWithAccount(providerId).stream().map(ProviderMemberEntity::getAccount)
                .filter(acc -> acc.getStatus() == AccountStatus.ACTIVE).toList();
    }

    private void inApp(AccountEntity account, NotificationType type, Map<String, Object> payload) {
        NotificationEntity n = new NotificationEntity();
        n.setAccount(account);
        n.setType(type);
        n.setPayload(payload);
        notifications.save(n);
    }

    private static NotificationType typeOf(ApplicationNoticeEmail.Kind kind) {
        return switch (kind) {
            case NEW_APPLICATION -> NotificationType.NEW_APPLICATION;
            case TRYOUT_INVITE -> NotificationType.TRYOUT_INVITE;
            default -> NotificationType.APPLICATION_STATUS;
        };
    }

    private static Map<String, Object> payload(ApplicationEntity a, UUID providerId, ApplicationStatus status) {
        Map<String, Object> p = new LinkedHashMap<>();
        p.put("applicationId", a.getId().toString());
        if (a.getCourse() != null) {
            p.put("courseId", a.getCourse().getId().toString());
        }
        if (providerId != null) {
            p.put("providerId", providerId.toString());
        }
        p.put("status", status.name());
        return p;
    }

    /** Application emails respect the EMAIL switch of the account (doc 20); the in-app row was written anyway. Security mail never comes here. */
    private void mail(ApplicationNoticeEmail email) {
        if (!preferences.isEnabled(email.accountId(), typeOf(email.kind()), NotificationChannel.EMAIL)) {
            return;
        }
        Runnable send = () -> {
            try {
                emailSender.sendApplicationNotice(email);
            } catch (RuntimeException e) {
                // No address and no message text in the log: the type and the account id are enough to find it.
                log.warn("application email {} for account {} could not be sent ({})", email.kind(), email.accountId(), e.getClass().getSimpleName());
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
