package com.kursbul.api.client;

import java.util.Map;

/** Sends one push to one device token (FCM in production, a fake in tests; docs/35-api-push.md). */
public interface PushSender {

    /** What happened to one send. {@code GONE}: the token is dead and is removed; {@code FAILED}: try again next time. */
    enum Result { SENT, GONE, FAILED, NOT_CONFIGURED }

    /**
     * @param channel the Android notification channel id (applications, messages, course_space, dues, courses)
     * @param data    string values only; the app opens the right page from them
     */
    record PushMessage(String title, String body, String channel, String tag, Map<String, String> data) { }

    boolean isConfigured();

    Result send(String token, PushMessage message);
}
