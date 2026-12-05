package com.kursbul.api.mapper.coursespace;

import com.kursbul.api.dto.coursespace.AnnouncementResponse;
import com.kursbul.api.dto.coursespace.CourseMemberResponse;
import com.kursbul.api.dto.coursespace.EventResponse;
import com.kursbul.api.entity.application.ApplicationEntity;
import com.kursbul.api.entity.coursespace.AnnouncementEntity;
import com.kursbul.api.entity.coursespace.CourseEventEntity;
import com.kursbul.api.service.coursespace.CourseSpaceReadService;

/** Entity to response mapping of the course space. */
public final class CourseSpaceMapper {

    private CourseSpaceMapper() {
    }

    /** The member's view: no counts. */
    public static AnnouncementResponse announcement(AnnouncementEntity a) {
        return announcement(a, null);
    }

    /** The provider's view: with the read count and the audience of the course ({@code counts} null = member view). */
    public static AnnouncementResponse announcement(AnnouncementEntity a, CourseSpaceReadService.Counts counts) {
        return new AnnouncementResponse(a.getId(), a.getCourse().getId(), a.getTitle(), a.getBody(), Boolean.TRUE.equals(a.getPinned()),
                a.getCreatedAt(), a.getUpdatedAt(), counts == null ? null : counts.readOf(a.getId()), counts == null ? null : counts.audience());
    }

    /** The member's view: no counts. */
    public static EventResponse event(CourseEventEntity e) {
        return event(e, null);
    }

    /** The provider's view: with the read count and the audience of the course ({@code counts} null = member view). */
    public static EventResponse event(CourseEventEntity e, CourseSpaceReadService.Counts counts) {
        return new EventResponse(e.getId(), e.getCourse().getId(), e.getCourse().getName(), e.getTitle(), e.getStartsAt(), e.getEndsAt(),
                e.getPlace(), e.getDescription(), e.getLinkUrl(), e.getCreatedAt(), e.getUpdatedAt(),
                counts == null ? null : counts.readOf(e.getId()), counts == null ? null : counts.audience());
    }

    public static CourseMemberResponse member(ApplicationEntity a) {
        return new CourseMemberResponse(a.getId(), a.getApplicantFirstName(), a.getApplicantLastName(), a.getAcceptedAt());
    }
}
