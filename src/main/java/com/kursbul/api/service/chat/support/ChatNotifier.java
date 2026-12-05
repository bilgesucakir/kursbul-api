package com.kursbul.api.service.chat.support;

import com.kursbul.api.entity.account.AccountEntity;
import com.kursbul.api.entity.account.enums.AccountStatus;
import com.kursbul.api.entity.chat.ConversationEntity;
import com.kursbul.api.entity.chat.enums.ChatSide;
import com.kursbul.api.entity.common.enums.NotificationChannel;
import com.kursbul.api.entity.common.enums.NotificationType;
import com.kursbul.api.entity.notification.NotificationEntity;
import com.kursbul.api.entity.provider.ProviderMemberEntity;
import com.kursbul.api.mail.ApplicationNoticeEmail;
import com.kursbul.api.mail.EmailSender;
import com.kursbul.api.repository.notification.NotificationRepository;
import com.kursbul.api.repository.provider.ProviderMemberRepository;
import com.kursbul.api.service.notification.support.NotificationPreferences;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * The notifications of a new chat message (doc 21). Push does not exist yet, so a message becomes an in-app
 * {@code NEW_MESSAGE} row for the other side (the user's account, or every active manager of the provider), written in
 * the sender's transaction. The notice is <b>coalesced</b>: a recipient who already has an unread notice for the thread
 * gets no second one until they read the thread (or the notice). The email follows the same rule: <b>one email exactly
 * when a new notice is written</b>, so at most one email per thread and recipient until they read, and only while their
 * EMAIL switch for NEW_MESSAGE is on. The payload and the email hold no message text, no name and no course.
 */
@Component
public class ChatNotifier {

    private static final Logger log = LoggerFactory.getLogger(ChatNotifier.class);

    private final NotificationRepository notifications;
    private final ProviderMemberRepository members;
    private final EmailSender emailSender;
    private final NotificationPreferences preferences;

    public ChatNotifier(NotificationRepository notifications, ProviderMemberRepository members, EmailSender emailSender,
                        NotificationPreferences preferences) {
        this.notifications = notifications;
        this.members = members;
        this.emailSender = emailSender;
        this.preferences = preferences;
    }

    /** @param from the side that wrote the message; the other side is told */
    public void newMessage(ConversationEntity c, ChatSide from) {
        List<AccountEntity> recipients = from == ChatSide.USER
                ? members.findAllWithAccount(c.getProvider().getId()).stream().map(ProviderMemberEntity::getAccount).toList()
                : List.of(c.getUserAccount());
        for (AccountEntity recipient : recipients) {
            if (recipient.getStatus() == AccountStatus.ACTIVE) {
                notifyOne(c, recipient);
            }
        }
    }

    private void notifyOne(ConversationEntity c, AccountEntity recipient) {
        if (notifications.hasUnreadMessageNotice(recipient.getId(), c.getId().toString())) {
            return;
        }
        NotificationEntity n = new NotificationEntity();
        n.setAccount(recipient);
        n.setType(NotificationType.NEW_MESSAGE);
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("conversationId", c.getId().toString());
        payload.put("providerId", c.getProvider().getId().toString());
        n.setPayload(payload);
        notifications.saveAndFlush(n);
        if (preferences.isEnabled(recipient.getId(), NotificationType.NEW_MESSAGE, NotificationChannel.EMAIL)) {
            mail(new ApplicationNoticeEmail(recipient.getId(), recipient.getEmail(), ApplicationNoticeEmail.Kind.NEW_MESSAGE, null, null, null, recipient.getLanguage()));
        }
    }

    /** After the transaction committed; a mail that cannot be sent is logged without any address and never fails the request. */
    private void mail(ApplicationNoticeEmail email) {
        Runnable send = () -> {
            try {
                emailSender.sendApplicationNotice(email);
            } catch (RuntimeException e) {
                log.warn("chat email for account {} could not be sent ({})", email.accountId(), e.getClass().getSimpleName());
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
