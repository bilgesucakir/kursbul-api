package com.kursbul.api.service.notification.support;

import com.kursbul.api.entity.common.enums.NotificationType;
import com.kursbul.api.entity.notification.NotificationEntity;
import com.kursbul.api.repository.account.AccountRepository;
import com.kursbul.api.repository.notification.CourseMatchDigestSentRepository;
import com.kursbul.api.repository.notification.NotificationRepository;
import com.kursbul.api.service.notification.support.CourseMatchQueries.Match;
import com.kursbul.api.util.notification.CourseMatchRules;
import java.time.Clock;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Delivers ONE weekly digest (doc 20), in its own transaction, so one failing account never stops the others: claims the week in
 * {@code course_match_digest_sent} (a conflict means it was sent before) and writes the in-app row; the push follows the commit through
 * {@link PushDispatcher}, which checks the account's {@code PUSH} switch again. No email (doc 06: push only).
 */
@Component
public class CourseMatchDigestNotifier {

    private final CourseMatchDigestSentRepository sent;
    private final NotificationRepository notifications;
    private final AccountRepository accounts;
    private final Clock clock;

    public CourseMatchDigestNotifier(CourseMatchDigestSentRepository sent, NotificationRepository notifications, AccountRepository accounts, Clock clock) {
        this.sent = sent;
        this.notifications = notifications;
        this.accounts = accounts;
        this.clock = clock;
    }

    /** True when the digest was claimed and written; false when this account already had this week's digest. */
    @Transactional
    public boolean deliver(Match m, LocalDate weekStart) {
        if (m.courseCount() <= 0 || sent.claim(m.accountId(), weekStart, m.courseCount(), clock.instant()) == 0) {
            return false;
        }
        NotificationEntity n = new NotificationEntity();
        n.setAccount(accounts.getReferenceById(m.accountId()));
        n.setType(NotificationType.NEW_COURSE_MATCH);
        n.setPayload(payload(m, weekStart));
        notifications.save(n);
        return true;
    }

    /**
     * The data of the row (no course, no names): {@code kind} WEEKLY_DIGEST, {@code courseCount}, {@code weekStart} (ISO Monday), {@code branchIds}
     * ("3,7"), {@code districtId} / {@code cityId} when the account has a location preference, and {@code searchQuery}: the query string of the
     * search to open ({@code /courses?<searchQuery>} on the web).
     */
    static Map<String, Object> payload(Match m, LocalDate weekStart) {
        Map<String, Object> p = new LinkedHashMap<>();
        p.put("kind", CourseMatchRules.KIND_WEEKLY);
        p.put("courseCount", m.courseCount());
        p.put("weekStart", weekStart.toString());
        p.put("branchIds", CourseMatchRules.branchIds(m.branchIds()));
        if (m.districtId() != null) {
            p.put("districtId", m.districtId());
        }
        if (m.cityId() != null) {
            p.put("cityId", m.cityId());
        }
        p.put("searchQuery", CourseMatchRules.searchQuery(m.branchIds(), m.districtId(), m.cityId()));
        return p;
    }
}
