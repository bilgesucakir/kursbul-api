package com.kursbul.api.service.coursejoin.support;

import com.kursbul.api.entity.account.AccountEntity;
import com.kursbul.api.entity.account.enums.AccountStatus;
import com.kursbul.api.entity.common.enums.NotificationType;
import com.kursbul.api.entity.coursejoin.CourseJoinEntity;
import com.kursbul.api.entity.notification.NotificationEntity;
import com.kursbul.api.entity.provider.ProviderMemberEntity;
import com.kursbul.api.repository.notification.NotificationRepository;
import com.kursbul.api.repository.provider.ProviderMemberRepository;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * In-app notifications of the course joins (doc 31). Push is not built and there is no email for joins (decision Q-E: the kurum hands out
 * the code, Kursbul sends no invitations), so each event is one in-app row written in the caller's transaction. The payload holds ids and
 * the status only. The existing types are reused: {@code NEW_APPLICATION} for "a new pending join" (to the kurum's managers) and
 * {@code APPLICATION_STATUS} for every answer (to the user; to the managers when the user withdraws). {@code kind = COURSE_JOIN} and
 * {@code joinId} tell the client it is a join and not an application.
 */
@Component
public class CourseJoinNotifier {

    private final NotificationRepository notifications;
    private final ProviderMemberRepository members;

    public CourseJoinNotifier(NotificationRepository notifications, ProviderMemberRepository members) {
        this.notifications = notifications;
        this.members = members;
    }

    /** A new pending join: every active manager of the provider (like a new application). */
    public void submitted(CourseJoinEntity join, UUID providerId) {
        for (AccountEntity manager : managers(providerId)) {
            write(manager, NotificationType.NEW_APPLICATION, payload(join, providerId));
        }
    }

    /** The user withdrew: the managers get a short in-app note. */
    public void withdrawn(CourseJoinEntity join, UUID providerId) {
        for (AccountEntity manager : managers(providerId)) {
            write(manager, NotificationType.APPLICATION_STATUS, payload(join, providerId));
        }
    }

    /** Accepted, rejected or expired: the account that asked. */
    public void decided(CourseJoinEntity join, UUID providerId) {
        write(join.getAccount(), NotificationType.APPLICATION_STATUS, payload(join, providerId));
    }

    private List<AccountEntity> managers(UUID providerId) {
        return members.findAllWithAccount(providerId).stream().map(ProviderMemberEntity::getAccount)
                .filter(a -> a.getStatus() == AccountStatus.ACTIVE).toList();
    }

    private static Map<String, Object> payload(CourseJoinEntity join, UUID providerId) {
        Map<String, Object> p = new LinkedHashMap<>();
        p.put("kind", "COURSE_JOIN");
        p.put("joinId", join.getId().toString());
        p.put("courseId", join.getCourse().getId().toString());
        p.put("providerId", providerId.toString());
        p.put("status", join.getStatus().name());
        return p;
    }

    private void write(AccountEntity account, NotificationType type, Map<String, Object> payload) {
        NotificationEntity n = new NotificationEntity();
        n.setAccount(account);
        n.setType(type);
        n.setPayload(payload);
        notifications.save(n);
    }
}
