package com.kursbul.api.client;

import static org.assertj.core.api.Assertions.assertThat;

import com.kursbul.api.client.PushSender.PushMessage;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

/** The FCM v1 message and the dead-token rule (docs/35-api-push.md). */
class FcmPushSenderTest {

    @Test
    @SuppressWarnings("unchecked")
    void theMessageGoesToTheInstallationIdAndOpensTheAppThroughItsAction() {
        Map<String, Object> m = FcmPushSender.message("fid123", new PushMessage("Yeni mesaj", "Kurum", "messages", "conv1", Map.of("type", "NEW_MESSAGE")));
        assertThat(m).containsEntry("fid", "fid123").doesNotContainKey("token");
        Map<String, Object> android = (Map<String, Object>) m.get("android");
        Map<String, Object> n = (Map<String, Object>) android.get("notification");
        assertThat(n).containsEntry("click_action", "com.kursbul.app.OPEN_NOTIFICATION").containsEntry("channel_id", "messages").containsEntry("tag", "conv1");
        assertThat((Map<String, Object>) m.get("notification")).containsEntry("title", "Yeni mesaj").containsEntry("body", "Kurum");
        assertThat((Map<String, Object>) FcmPushSender.message("f", new PushMessage("T", null, "applications", null, Map.of())).get("notification"))
                .doesNotContainKey("body");
    }

    @Test
    void onlyAGoneTokenIsRemoved() {
        assertThat(FcmPushSender.gone(HttpStatus.NOT_FOUND, "{\"error\":{\"status\":\"NOT_FOUND\"}}")).isTrue();
        assertThat(FcmPushSender.gone(HttpStatus.BAD_REQUEST, "UNREGISTERED")).isTrue();
        assertThat(FcmPushSender.gone(HttpStatus.TOO_MANY_REQUESTS, "QUOTA_EXCEEDED")).isFalse();
        assertThat(FcmPushSender.gone(HttpStatus.INTERNAL_SERVER_ERROR, "")).isFalse();
    }
}
