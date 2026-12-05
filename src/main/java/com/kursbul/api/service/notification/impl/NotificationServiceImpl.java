package com.kursbul.api.service.notification.impl;

import com.kursbul.api.dto.common.PageResponse;
import com.kursbul.api.dto.notification.NotificationResponse;
import com.kursbul.api.dto.notification.ReadAllResponse;
import com.kursbul.api.dto.notification.UnreadCountResponse;
import com.kursbul.api.entity.notification.NotificationEntity;
import com.kursbul.api.exception.ApiException;
import com.kursbul.api.repository.notification.NotificationRepository;
import com.kursbul.api.service.notification.NotificationService;
import java.time.Clock;
import java.util.UUID;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** The in-app inbox of one account (doc 20). Every lookup is scoped by the account of the path: another account's notification is a 404. */
@Service
public class NotificationServiceImpl implements NotificationService {

    private static final Sort NEWEST_FIRST = Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id"));

    private final NotificationRepository notifications;
    private final Clock clock;

    public NotificationServiceImpl(NotificationRepository notifications, Clock clock) {
        this.notifications = notifications;
        this.clock = clock;
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<NotificationResponse> list(UUID accountId, boolean unreadOnly, int page, int size) {
        PageRequest p = PageRequest.of(page, size, NEWEST_FIRST);
        var result = unreadOnly ? notifications.findByAccount_IdAndReadAtIsNull(accountId, p) : notifications.findByAccount_Id(accountId, p);
        return PageResponse.of(result, NotificationServiceImpl::response);
    }

    @Override
    @Transactional(readOnly = true)
    public UnreadCountResponse unreadCount(UUID accountId) {
        return new UnreadCountResponse(notifications.countByAccount_IdAndReadAtIsNull(accountId));
    }

    /** Marks one as read. Reading a read notification again changes nothing (the first read time stays). */
    @Override
    @Transactional
    public NotificationResponse markRead(UUID accountId, UUID notificationId) {
        NotificationEntity n = notifications.findByIdAndAccount_Id(notificationId, accountId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOTIFICATION_NOT_FOUND", "Notification not found."));
        if (n.getReadAt() == null) {
            n.setReadAt(now());
            notifications.saveAndFlush(n);
        }
        return response(n);
    }

    @Override
    @Transactional
    public ReadAllResponse markAllRead(UUID accountId) {
        return new ReadAllResponse(notifications.markAllRead(accountId, now()));
    }

    /** The database keeps microseconds: use the same precision so the answer equals what is read later. */
    private java.time.Instant now() {
        return clock.instant().truncatedTo(java.time.temporal.ChronoUnit.MICROS);
    }

    static NotificationResponse response(NotificationEntity n) {
        return new NotificationResponse(n.getId(), n.getType(), n.getPayload(), n.getReadAt() != null, n.getReadAt(), n.getCreatedAt());
    }
}
