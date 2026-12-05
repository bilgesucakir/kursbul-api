package com.kursbul.api.dto.notification;

import com.kursbul.api.entity.common.enums.NotificationChannel;
import com.kursbul.api.entity.common.enums.NotificationType;
import jakarta.validation.constraints.NotNull;

/** One switch: a notification type on one channel. */
public record PreferenceItem(@NotNull NotificationType type, @NotNull NotificationChannel channel, @NotNull Boolean enabled) {
}
