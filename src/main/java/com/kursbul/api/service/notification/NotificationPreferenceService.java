package com.kursbul.api.service.notification;

import com.kursbul.api.dto.notification.PreferencesRequest;
import com.kursbul.api.dto.notification.PreferencesResponse;
import java.util.UUID;

/** GET and PUT of the notification switches of one account (doc 20). */
public interface NotificationPreferenceService {

    PreferencesResponse get(UUID accountId);

    PreferencesResponse put(UUID accountId, PreferencesRequest req);
}
