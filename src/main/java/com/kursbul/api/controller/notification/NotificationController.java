package com.kursbul.api.controller.notification;

import com.kursbul.api.dto.common.PageResponse;
import com.kursbul.api.dto.notification.NotificationResponse;
import com.kursbul.api.dto.notification.PreferencesRequest;
import com.kursbul.api.dto.notification.PreferencesResponse;
import com.kursbul.api.dto.notification.ReadAllResponse;
import com.kursbul.api.dto.notification.UnreadCountResponse;
import com.kursbul.api.service.notification.NotificationPreferenceService;
import com.kursbul.api.service.notification.NotificationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.util.UUID;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** The in-app inbox and the notification switches of one account (doc 20). Self only (an admin gets 403 as well). */
@Tag(name = "Notifications", description = "In-app inbox and notification preferences")
@RestController
@RequestMapping(path = "/api/v1/accounts/{accountId}", produces = MediaType.APPLICATION_JSON_VALUE)
public class NotificationController {

    private static final String SELF = "@access.isSelf(#accountId)";

    private final NotificationService notifications;
    private final NotificationPreferenceService preferences;

    public NotificationController(NotificationService notifications, NotificationPreferenceService preferences) {
        this.notifications = notifications;
        this.preferences = preferences;
    }

    @Operation(summary = "My notifications, newest first (unreadOnly=true for the unread ones)")
    @GetMapping("/notifications")
    @PreAuthorize(SELF)
    public PageResponse<NotificationResponse> list(@PathVariable UUID accountId,
                                                   @RequestParam(defaultValue = "false") boolean unreadOnly,
                                                   @RequestParam(defaultValue = "0") @Min(0) int page,
                                                   @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return notifications.list(accountId, unreadOnly, page, size);
    }

    @Operation(summary = "The number of unread notifications")
    @GetMapping("/notifications/unread-count")
    @PreAuthorize(SELF)
    public UnreadCountResponse unreadCount(@PathVariable UUID accountId) {
        return notifications.unreadCount(accountId);
    }

    @Operation(summary = "Mark one notification as read")
    @PostMapping("/notifications/{notificationId}/read")
    @PreAuthorize(SELF)
    public NotificationResponse markRead(@PathVariable UUID accountId, @PathVariable UUID notificationId) {
        return notifications.markRead(accountId, notificationId);
    }

    @Operation(summary = "Mark all my notifications as read")
    @PostMapping("/notifications/read-all")
    @PreAuthorize(SELF)
    public ReadAllResponse markAllRead(@PathVariable UUID accountId) {
        return notifications.markAllRead(accountId);
    }

    @Operation(summary = "My notification switches (every type on every channel; defaults where nothing was stored)")
    @GetMapping("/notification-preferences")
    @PreAuthorize(SELF)
    public PreferencesResponse getPreferences(@PathVariable UUID accountId) {
        return preferences.get(accountId);
    }

    @Operation(summary = "Change notification switches (only the listed ones change)")
    @PutMapping(path = "/notification-preferences", consumes = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize(SELF)
    public PreferencesResponse putPreferences(@PathVariable UUID accountId, @Valid @RequestBody PreferencesRequest request) {
        return preferences.put(accountId, request);
    }
}
