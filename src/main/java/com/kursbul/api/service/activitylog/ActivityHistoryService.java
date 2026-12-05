package com.kursbul.api.service.activitylog;

import com.kursbul.api.dto.activitylog.ActivityEntryResponse;
import com.kursbul.api.dto.activitylog.ActorKind;
import com.kursbul.api.dto.common.PageResponse;
import java.time.LocalDate;
import java.util.UUID;

/**
 * The history a provider sees (doc 11 "Who sees what", doc 22): only entries whose {@code provider_id} is this provider, so
 * only its own targets. The controller lets in OWNER and STAFF; users never see the log and an admin has no provider route
 * (the admin view is a later step).
 * <ul>
 *   <li><b>OWNER</b>: every entry of the provider, except the chat and report entries (a message thread is not team history).</li>
 *   <li><b>STAFF</b>: "course and application history" only: targets COURSE, APPLICATION, ANNOUNCEMENT and COURSE_EVENT.</li>
 * </ul>
 * A {@code targetId} must belong to the provider (its course, application, location, itself, or something its log already
 * mentions); anything else is a 404 {@code TARGET_NOT_FOUND}, the same for a foreign and an unknown id.
 */
public interface ActivityHistoryService {

    PageResponse<ActivityEntryResponse> history(UUID providerId, String targetType, UUID targetId, ActorKind actorKind, LocalDate from, LocalDate to, int page, int size);
}
