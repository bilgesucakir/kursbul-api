package com.kursbul.api.service.notification;

import com.kursbul.api.dto.common.PageResponse;
import com.kursbul.api.dto.notification.NotificationResponse;
import com.kursbul.api.dto.notification.ReadAllResponse;
import com.kursbul.api.dto.notification.UnreadCountResponse;
import java.util.UUID;

/** The in-app inbox of one account (doc 20). Every lookup is scoped by the account of the path: another account's notification is a 404. */
public interface NotificationService {

    PageResponse<NotificationResponse> list(UUID accountId, boolean unreadOnly, int page, int size);

    UnreadCountResponse unreadCount(UUID accountId);

    /** Marks one as read. Reading a read notification again changes nothing (the first read time stays). */
    NotificationResponse markRead(UUID accountId, UUID notificationId);

    ReadAllResponse markAllRead(UUID accountId);
}
