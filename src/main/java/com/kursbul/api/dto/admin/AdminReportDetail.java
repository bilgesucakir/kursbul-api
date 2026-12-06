package com.kursbul.api.dto.admin;

import com.kursbul.api.dto.image.ImageResponse;
import com.kursbul.api.entity.chat.enums.ChatSide;
import com.kursbul.api.entity.course.enums.CourseStatus;
import com.kursbul.api.entity.course.enums.LessonFormat;
import com.kursbul.api.entity.image.enums.ImageKind;
import com.kursbul.api.entity.provider.enums.ProviderType;
import com.kursbul.api.entity.reference.enums.CourseType;
import com.kursbul.api.entity.review.enums.ReportStatus;
import com.kursbul.api.entity.review.enums.ReportTargetType;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * A report with the context of what was reported. {@code target.exists} is false when the target is gone (deleted course,
 * provider, thread or account). Only the part that matches {@code targetType} is filled.
 */
public record AdminReportDetail(UUID id, ReportTargetType targetType, UUID targetId, ReportStatus status, String reason, AdminPerson reporter,
                                Instant createdAt, Instant resolvedAt, AdminPerson resolvedBy, String resolutionNote, Target target) {

    public record Target(boolean exists, MessageContext message, CourseContext course, ProviderContext provider, ImageContext image) {
    }

    /** The reported message with up to 5 messages before and 5 after it, all from the same thread. */
    public record MessageContext(UUID conversationId, UUID providerId, String providerName, AdminPerson user, MessageItem reported,
                                 List<MessageItem> before, List<MessageItem> after) {
    }

    /** {@code sender} is the account that wrote it (null if that account was deleted); {@code senderName} its holder's name. */
    public record MessageItem(UUID id, ChatSide side, UUID senderAccountId, String senderName, String body, Instant createdAt) {
    }

    public record CourseContext(UUID id, String name, CourseType type, LessonFormat lessonFormat, CourseStatus status, boolean acceptingApplications,
                                boolean publiclyVisible, UUID providerId, String providerName, boolean providerActive) {
    }

    /** The reported picture: its kind, its owner and where it hangs (course or venue), the addresses of its three files, and whether the public can see it now. */
    public record ImageContext(UUID id, ImageKind kind, UUID providerId, String providerName, UUID courseId, UUID locationId,
                               ImageResponse image, boolean publiclyVisible) {
    }

    public record ProviderContext(UUID id, String name, ProviderType providerType, boolean active, boolean publiclyVisible) {
    }
}
