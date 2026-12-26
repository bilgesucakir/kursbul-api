package com.kursbul.api.service.notification.support;

import com.kursbul.api.client.PushSender;
import com.kursbul.api.client.PushSender.PushMessage;
import com.kursbul.api.client.PushSender.Result;
import com.kursbul.api.config.PushProperties;
import com.kursbul.api.entity.account.AccountEntity;
import com.kursbul.api.entity.account.DeviceTokenEntity;
import com.kursbul.api.entity.account.enums.AccountStatus;
import com.kursbul.api.entity.account.enums.DevicePlatform;
import com.kursbul.api.entity.common.enums.NotificationChannel;
import com.kursbul.api.entity.common.enums.NotificationType;
import com.kursbul.api.entity.notification.NotificationEntity;
import com.kursbul.api.repository.account.DeviceTokenRepository;
import com.kursbul.api.repository.course.CourseRepository;
import com.kursbul.api.repository.notification.NotificationRepository;
import com.kursbul.api.repository.provider.ProviderMemberRepository;
import com.kursbul.api.repository.provider.ProviderRepository;
import jakarta.annotation.PreDestroy;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Sends every new in-app notification as a push to the phones of its account (docs/35-api-push.md), after the transaction that
 * wrote it committed and on a background thread, so a slow or failing FCM never holds up or fails a request. The account's PUSH
 * switch of the type decides (the same switches as e-mail). Tokens FCM calls dead are removed.
 */
@Component
public class PushDispatcher {

    private static final Logger log = LoggerFactory.getLogger(PushDispatcher.class);
    private static final EnumSet<DevicePlatform> PHONES = EnumSet.of(DevicePlatform.ANDROID, DevicePlatform.IOS);

    private final PushProperties props;
    private final PushSender sender;
    private final NotificationRepository notifications;
    private final DeviceTokenRepository devices;
    private final NotificationPreferences preferences;
    private final ProviderMemberRepository members;
    private final CourseRepository courses;
    private final ProviderRepository providers;
    private final TransactionTemplate readTx;
    private final TransactionTemplate writeTx;
    private final ThreadPoolTaskExecutor executor;

    record Prepared(List<String> tokens, PushMessage message) { }

    public PushDispatcher(PushProperties props, PushSender sender, NotificationRepository notifications, DeviceTokenRepository devices,
                          NotificationPreferences preferences, ProviderMemberRepository members, CourseRepository courses,
                          ProviderRepository providers, PlatformTransactionManager txManager) {
        this.props = props;
        this.sender = sender;
        this.notifications = notifications;
        this.devices = devices;
        this.preferences = preferences;
        this.members = members;
        this.courses = courses;
        this.providers = providers;
        this.readTx = new TransactionTemplate(txManager);
        this.readTx.setReadOnly(true);
        // own transactions: when not async this runs in afterCommit, where the finished transaction is still bound
        this.readTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.writeTx = new TransactionTemplate(txManager);
        this.writeTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.executor = new ThreadPoolTaskExecutor();
        executor.setThreadNamePrefix("push-");
        executor.setCorePoolSize(2);
        executor.setMaxPoolSize(4);
        executor.setQueueCapacity(2000);
        executor.initialize();
    }

    @PreDestroy
    void stop() {
        executor.shutdown();
    }

    /** Called when a notification row is written; the push goes out only if that transaction commits. */
    public void created(UUID notificationId) {
        if (!sender.isConfigured() || notificationId == null) {
            return;
        }
        Runnable run = () -> {
            try {
                dispatch(notificationId);
            } catch (RuntimeException e) {
                log.warn("push for notification {} failed ({})", notificationId, e.getClass().getSimpleName());
            }
        };
        Runnable start = props.async() ? () -> executor.execute(run) : run;
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    start.run();
                }
            });
        } else {
            start.run();
        }
    }

    void dispatch(UUID notificationId) {
        Prepared p = readTx.execute(s -> prepare(notificationId));
        if (p == null) {
            return;
        }
        List<String> gone = new ArrayList<>();
        for (String token : p.tokens()) {
            if (sender.send(token, p.message()) == Result.GONE) {
                gone.add(token);
            }
        }
        if (!gone.isEmpty()) {
            writeTx.executeWithoutResult(s -> devices.deleteByTokenIn(gone));
        }
    }

    private Prepared prepare(UUID notificationId) {
        NotificationEntity n = notifications.findById(notificationId).orElse(null);
        if (n == null) {
            return null;
        }
        AccountEntity account = n.getAccount();
        if (account.getStatus() != AccountStatus.ACTIVE || !preferences.isEnabled(account.getId(), n.getType(), NotificationChannel.PUSH)) {
            return null;
        }
        List<String> tokens = devices.findByAccount_IdAndPlatformIn(account.getId(), PHONES).stream().map(DeviceTokenEntity::getToken).toList();
        if (tokens.isEmpty()) {
            return null;
        }
        Map<String, Object> payload = n.getPayload() == null ? Map.of() : n.getPayload();
        if ("HEALTH_CONSENT_WITHDRAWN".equals(payload.get("status"))) {
            return null; // owner 2026-12-26: only in the Bildirimler list, no push
        }
        String providerId = payload.get("providerId") instanceof String s ? s : null;
        boolean manager = providerId != null && members.findByAccountId(account.getId())
                .map(m -> m.getProvider().getId().toString()).filter(providerId::equals).isPresent();
        Map<String, String> data = new LinkedHashMap<>();
        data.put("notificationId", n.getId().toString());
        data.put("type", n.getType().name());
        data.put("side", manager ? "manager" : "user");
        payload.forEach((k, v) -> {
            if (v != null && !data.containsKey(k)) {
                data.put(k, String.valueOf(v));
            }
        });
        String tag = n.getType() == NotificationType.NEW_MESSAGE ? data.get("conversationId") : null;
        PushMessage message = new PushMessage(PushTexts.title(n.getType(), payload, manager, account.getLanguage()),
                body(n.getType(), payload, manager), PushTexts.channel(n.getType(), payload), tag, data);
        return new Prepared(tokens, message);
    }

    /** The course name, or for the user the kurum name; never the text of a message or an announcement. */
    private String body(NotificationType type, Map<String, Object> payload, boolean manager) {
        if (type == NotificationType.DUES_REMINDER) {
            return payload.get("providerName") instanceof String s ? s : null;
        }
        Optional<String> course = uuid(payload.get("courseId")).flatMap(courses::findById).map(c -> c.getName());
        if (course.isPresent()) {
            return course.get();
        }
        if (!manager) {
            return uuid(payload.get("providerId")).flatMap(providers::findById).map(pr -> pr.getName()).orElse(null);
        }
        return null;
    }

    private static Optional<UUID> uuid(Object v) {
        try {
            return v instanceof String s ? Optional.of(UUID.fromString(s)) : Optional.empty();
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }
}
