package com.kursbul.api.service.coursespace.support;

import com.kursbul.api.entity.account.AccountEntity;
import com.kursbul.api.entity.application.enums.ApplicationStatus;
import com.kursbul.api.entity.common.enums.NotificationType;
import com.kursbul.api.entity.course.CourseEntity;
import com.kursbul.api.entity.notification.NotificationEntity;
import com.kursbul.api.repository.account.AccountRepository;
import com.kursbul.api.repository.application.ApplicationRepository;
import com.kursbul.api.repository.notification.NotificationRepository;
import com.kursbul.api.repository.student.CourseEnrolmentRepository;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * In-app notifications of the course space (doc 06): one row per member account (an account with two accepted children
 * in the course gets one), written in the caller's transaction. The payload holds ids only. Push does not exist yet,
 * and doc 06 says push only (no email) for these two, so there is nothing else to send. The in-app rows are written
 * whatever the preferences say.
 */
@Component
public class CourseSpaceNotifier {

    private final ApplicationRepository applications;
    private final NotificationRepository notifications;
    private final AccountRepository accounts;
    private final CourseEnrolmentRepository enrolments;

    public CourseSpaceNotifier(ApplicationRepository applications, NotificationRepository notifications, AccountRepository accounts,
                               CourseEnrolmentRepository enrolments) {
        this.enrolments = enrolments;
        this.applications = applications;
        this.notifications = notifications;
        this.accounts = accounts;
    }

    /** @return the number of accounts notified */
    public int newAnnouncement(CourseEntity course, UUID announcementId) {
        return notifyMembers(course, NotificationType.NEW_ANNOUNCEMENT, "announcementId", announcementId);
    }

    /** @return the number of accounts notified */
    public int newEvent(CourseEntity course, UUID eventId) {
        return notifyMembers(course, NotificationType.NEW_EVENT, "eventId", eventId);
    }

    private int notifyMembers(CourseEntity course, NotificationType type, String idKey, UUID id) {
        // Members: accepted applicants, and accounts linked to a student with an open enrolment (accepted joins, doc 31); each account once.
        java.util.Set<UUID> members = new LinkedHashSet<>(applications.findMemberAccountIds(course.getId(), ApplicationStatus.ACCEPTED));
        members.addAll(enrolments.findOpenLinkedAccountIds(course.getId()));
        List<UUID> accountIds = new ArrayList<>(members);
        List<NotificationEntity> rows = new ArrayList<>(accountIds.size());
        for (UUID accountId : accountIds) {
            NotificationEntity n = new NotificationEntity();
            AccountEntity account = accounts.getReferenceById(accountId);
            n.setAccount(account);
            n.setType(type);
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("courseId", course.getId().toString());
            payload.put(idKey, id.toString());
            n.setPayload(payload);
            rows.add(n);
        }
        notifications.saveAll(rows);
        return rows.size();
    }
}
