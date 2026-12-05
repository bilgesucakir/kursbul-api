package com.kursbul.api.service.admin.support;

import com.kursbul.api.entity.activitylog.enums.ActorRole;
import com.kursbul.api.security.Caller;
import com.kursbul.api.service.activitylog.ActivityLogService;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Writes the activity-log entry of an admin action or view (doc 11, doc 23): the actor is the calling admin, the role
 * {@code ADMIN}. Joins the caller's transaction, so a view is recorded exactly when it was served. Ids and fixed words
 * only; the admin's note is the one free text and the controller documents that it must hold no personal data.
 */
@Component
public class AdminAudit {

    private final ActivityLogService log;

    public AdminAudit(ActivityLogService log) {
        this.log = log;
    }

    public void record(String action, String targetType, UUID targetId, UUID providerId, UUID subjectAccountId, Map<String, Object> details) {
        log.record(Caller.accountId(), ActorRole.ADMIN, providerId, subjectAccountId, action, targetType, targetId, details);
    }

    /** {@code {"note": ...}} (only when a note was given), plus the extra pairs {@code key, value, key, value ...}. */
    public static Map<String, Object> details(String note, Object... pairs) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i + 1 < pairs.length; i += 2) {
            m.put(String.valueOf(pairs[i]), pairs[i + 1]);
        }
        if (note != null) {
            m.put("note", note);
        }
        return m;
    }

    /** The note trimmed, or null when empty. */
    public static String note(String raw) {
        if (raw == null) {
            return null;
        }
        String t = raw.trim();
        return t.isEmpty() ? null : t;
    }
}
