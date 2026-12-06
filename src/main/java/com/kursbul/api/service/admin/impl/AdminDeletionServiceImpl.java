package com.kursbul.api.service.admin.impl;

import com.kursbul.api.dto.admin.AdminDeletionResponse;
import com.kursbul.api.entity.account.AccountEntity;
import com.kursbul.api.entity.account.enums.AccountType;
import com.kursbul.api.entity.course.CourseEntity;
import com.kursbul.api.exception.ApiException;
import com.kursbul.api.mapper.admin.AdminViews;
import com.kursbul.api.repository.course.CourseRepository;
import com.kursbul.api.security.Caller;
import com.kursbul.api.service.account.AccountDeletionService;
import com.kursbul.api.service.admin.AdminDeletionService;
import com.kursbul.api.service.admin.support.AdminAudit;
import com.kursbul.api.service.course.CourseService;
import com.kursbul.api.service.provider.ProviderDeletionService;
import com.kursbul.api.util.activitylog.ActivityActions;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Admin deletions (doc 23 section 6). The entries are written <b>after</b> the deletion and without a subject account or provider scope:
 * the deletion removes the activity log of the account or the provider (doc 07), and this entry must survive it. It holds the deleted
 * id, the counts and the note, never a name.
 */
@Service
public class AdminDeletionServiceImpl implements AdminDeletionService {

    private final AccountDeletionService accountDeletion;
    private final ProviderDeletionService providerDeletion;
    private final CourseService courses;
    private final CourseRepository courseRows;
    private final AdminViews views;
    private final AdminAudit audit;
    private final NamedParameterJdbcTemplate jdbc;

    public AdminDeletionServiceImpl(AccountDeletionService accountDeletion, ProviderDeletionService providerDeletion, CourseService courses,
                                    CourseRepository courseRows, AdminViews views, AdminAudit audit, NamedParameterJdbcTemplate jdbc) {
        this.accountDeletion = accountDeletion;
        this.providerDeletion = providerDeletion;
        this.courses = courses;
        this.courseRows = courseRows;
        this.views = views;
        this.audit = audit;
        this.jdbc = jdbc;
    }

    @Override
    @Transactional
    public AdminDeletionResponse deleteAccount(UUID accountId, String rawNote) {
        AccountEntity a = views.loadAccount(accountId);
        if (a.getAccountType() == AccountType.ADMIN || accountId.equals(Caller.accountId())) {
            throw new ApiException(HttpStatus.CONFLICT, "ADMIN_ACCOUNT_PROTECTED", "An admin account cannot be deleted.");
        }
        Map<String, Long> removed = counts(Map.of("id", accountId),
                "applications", "select count(*) from application where account_id = :id",
                "conversations", "select count(*) from conversation where user_account_id = :id");
        accountDeletion.deleteWithoutReauthentication(accountId);
        audit.record(ActivityActions.ADMIN_ACCOUNT_DELETED, ActivityActions.TARGET_ACCOUNT, accountId, null, null,
                AdminAudit.details(AdminAudit.note(rawNote)));
        return new AdminDeletionResponse(accountId, ActivityActions.TARGET_ACCOUNT, removed);
    }

    @Override
    @Transactional
    public AdminDeletionResponse deleteProvider(UUID providerId, String rawNote) {
        views.loadProvider(providerId);
        Map<String, Long> removed = counts(Map.of("id", providerId),
                "courses", "select count(*) from course where provider_id = :id",
                "locations", "select count(*) from location where provider_id = :id",
                "applications", "select count(*) from application a join course c on c.id = a.course_id where c.provider_id = :id",
                "conversations", "select count(*) from conversation where provider_id = :id");
        providerDeletion.deleteWithoutReauthentication(providerId);
        // No provider scope: the provider's log is gone with it, and this entry must stay.
        audit.record(ActivityActions.ADMIN_PROVIDER_DELETED, ActivityActions.TARGET_PROVIDER, providerId, null, null,
                AdminAudit.details(AdminAudit.note(rawNote)));
        return new AdminDeletionResponse(providerId, ActivityActions.TARGET_PROVIDER, removed);
    }

    @Override
    @Transactional
    public AdminDeletionResponse deleteCourse(UUID courseId, String rawNote) {
        CourseEntity c = courseRows.findById(courseId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "COURSE_NOT_FOUND", "Course not found."));
        UUID providerId = c.getProvider().getId();
        courses.delete(providerId, courseId);
        // Scoped to the provider: the team sees that Kursbul deleted the course, with the note.
        audit.record(ActivityActions.ADMIN_COURSE_DELETED, ActivityActions.TARGET_COURSE, courseId, providerId, null,
                AdminAudit.details(AdminAudit.note(rawNote)));
        return new AdminDeletionResponse(courseId, ActivityActions.TARGET_COURSE, Map.of());
    }

    /** {@code name, sql, name, sql ...}, each a count with the same parameters. */
    private Map<String, Long> counts(Map<String, Object> params, String... namesAndSql) {
        Map<String, Long> out = new LinkedHashMap<>();
        for (int i = 0; i + 1 < namesAndSql.length; i += 2) {
            Long n = jdbc.queryForObject(namesAndSql[i + 1], params, Long.class);
            out.put(namesAndSql[i], n == null ? 0L : n);
        }
        return out;
    }
}
