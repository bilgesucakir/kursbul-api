package com.kursbul.api.service.notification.support;

import com.kursbul.api.entity.account.NotificationPreferenceEntity;
import com.kursbul.api.entity.account.NotificationPreferenceId;
import com.kursbul.api.entity.common.enums.NotificationChannel;
import com.kursbul.api.entity.common.enums.NotificationType;
import com.kursbul.api.repository.account.NotificationPreferenceRepository;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Reads the notification switches of an account (doc 12, section 2). A missing row means the default: everything is on
 * (the weekly course digest too, owner decision 2026-12-29, doc 06). Used by the senders of email (and later push);
 * in-app rows are written whatever the preferences say. Security mail (codes, invitations) never asks here.
 */
@Component
public class NotificationPreferences {

    private final NotificationPreferenceRepository preferences;

    public NotificationPreferences(NotificationPreferenceRepository preferences) {
        this.preferences = preferences;
    }

    /** The value of a switch without a stored row. {@code CourseMatchQueries} follows the same rule in SQL. */
    public static final boolean DEFAULT = true;

    public boolean isEnabled(UUID accountId, NotificationType type, NotificationChannel channel) {
        return preferences.findById(new NotificationPreferenceId(accountId, type, channel))
                .map(NotificationPreferenceEntity::getEnabled).orElse(DEFAULT);
    }
}
