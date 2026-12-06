package com.kursbul.api.service.admin;

import com.kursbul.api.dto.admin.AdminAccountItem;
import com.kursbul.api.dto.admin.AdminApplicationDetail;
import com.kursbul.api.dto.admin.AdminApplicationItem;
import com.kursbul.api.dto.admin.AdminBranchTree;
import com.kursbul.api.dto.admin.AdminCustomBranch;
import com.kursbul.api.dto.admin.AdminOverview;
import com.kursbul.api.dto.common.PageResponse;
import com.kursbul.api.entity.account.enums.AccountStatus;
import com.kursbul.api.entity.account.enums.AccountType;
import com.kursbul.api.entity.application.enums.ApplicationStatus;
import com.kursbul.api.entity.reference.enums.CourseType;
import java.time.LocalDate;
import java.util.UUID;

/**
 * The admin panel's lists and counts (doc 23 section 7): overview, account list (A1), application list and detail (without health
 * data, A6), branch counts and the "Diğer" names. Pages of people (accounts, applications) and a single application are logged.
 */
public interface AdminDirectoryService {

    AdminOverview overview();

    /** Newest first. {@code q} matches the first and last name (case insensitive, contains); never the email or phone. Logged per page. */
    PageResponse<AdminAccountItem> accounts(AccountType type, AccountStatus status, String q, int page, int size);

    /** Newest first; {@code from} / {@code to} are inclusive local days (Istanbul) of {@code submittedAt}. Logged per page. */
    PageResponse<AdminApplicationItem> applications(ApplicationStatus status, UUID courseId, UUID providerId, CourseType type, LocalDate from,
                                                    LocalDate to, int page, int size);

    /** Logged ({@code ADMIN_APPLICATION_VIEWED}, subject = the applying account). Never the health data. */
    AdminApplicationDetail application(UUID applicationId);

    AdminBranchTree branches();

    PageResponse<AdminCustomBranch> customBranches(CourseType type, int page, int size);
}
