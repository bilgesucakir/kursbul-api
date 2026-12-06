package com.kursbul.api.service.provider.impl;

import com.kursbul.api.config.RateLimitProperties;
import com.kursbul.api.dto.provider.DeleteProviderRequest;
import com.kursbul.api.entity.account.AccountEntity;
import com.kursbul.api.entity.account.AuthIdentityEntity;
import com.kursbul.api.entity.account.OneTimeCodeEntity;
import com.kursbul.api.entity.account.enums.AuthMethod;
import com.kursbul.api.entity.account.enums.OneTimeCodePurpose;
import com.kursbul.api.entity.activitylog.enums.ActorRole;
import com.kursbul.api.entity.application.enums.ApplicationStatus;
import com.kursbul.api.exception.ApiException;
import com.kursbul.api.mail.CodeEmail;
import com.kursbul.api.mail.EmailSender;
import com.kursbul.api.repository.account.AccountRepository;
import com.kursbul.api.repository.account.AuthIdentityRepository;
import com.kursbul.api.repository.activitylog.ActivityLogRepository;
import com.kursbul.api.repository.application.ApplicationRepository;
import com.kursbul.api.repository.provider.ProviderRepository;
import com.kursbul.api.security.Caller;
import com.kursbul.api.security.ratelimit.RateLimiter;
import com.kursbul.api.service.activitylog.ActivityLogService;
import com.kursbul.api.service.application.support.ApplicationNotifier;
import com.kursbul.api.service.auth.OneTimeCodeService;
import com.kursbul.api.service.auth.PasswordService;
import com.kursbul.api.service.provider.ProviderDeletionService;
import com.kursbul.api.service.provider.support.ProviderAccess;
import com.kursbul.api.util.activitylog.ActivityActions;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Deletes a provider for real (doc 07, "Provider deletion"). Only an OWNER, and only after re-authentication with the
 * current password or, for accounts without a password, a DELETE_PROVIDER code sent by email. The database cascades
 * to members (the manager accounts stay), key people, locations, courses and their children, images, conversations,
 * export jobs and invitations. The provider's activity log is deleted too; the deletion itself is logged without a
 * provider scope (and without any personal value), so it survives.
 */
@Service
public class ProviderDeletionServiceImpl implements ProviderDeletionService {

    private final ProviderRepository providers;
    private final AccountRepository accounts;
    private final AuthIdentityRepository identities;
    private final ActivityLogRepository activityLog;
    private final ActivityLogService activity;
    private final OneTimeCodeService codes;
    private final PasswordService passwords;
    private final EmailSender emailSender;
    private final RateLimiter rateLimiter;
    private final RateLimitProperties limits;
    private final ProviderAccess access;
    private final ApplicationRepository applications;
    private final ApplicationNotifier applicationNotifier;

    public ProviderDeletionServiceImpl(ProviderRepository providers, AccountRepository accounts, AuthIdentityRepository identities,
                                       ActivityLogRepository activityLog, ActivityLogService activity, OneTimeCodeService codes,
                                       PasswordService passwords, EmailSender emailSender, RateLimiter rateLimiter,
                                       RateLimitProperties limits, ProviderAccess access, ApplicationRepository applications,
                                       ApplicationNotifier applicationNotifier) {
        this.providers = providers;
        this.accounts = accounts;
        this.identities = identities;
        this.activityLog = activityLog;
        this.activity = activity;
        this.codes = codes;
        this.passwords = passwords;
        this.emailSender = emailSender;
        this.rateLimiter = rateLimiter;
        this.limits = limits;
        this.access = access;
        this.applications = applications;
        this.applicationNotifier = applicationNotifier;
    }

    /** Sends a DELETE_PROVIDER code. Only for owners without a password (the others confirm with the password). */
    @Override
    @Transactional
    public void sendCode(UUID providerId, String ip) {
        access.requireOwner(providerId);
        UUID accountId = Caller.accountId();
        if (identities.existsByAccount_IdAndMethod(accountId, AuthMethod.EMAIL_PASSWORD)) {
            throw new ApiException(HttpStatus.CONFLICT, "PASSWORD_REAUTH_REQUIRED",
                    "This account confirms deleting the provider with its password.");
        }
        rateLimiter.check("resend-ip", ip, limits.resendPerIp(), limits.resendWindow());
        rateLimiter.check("resend-account", accountId.toString(), limits.resendPerAccount(), limits.resendWindow());
        AccountEntity account = accounts.findById(accountId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Not found."));
        String code = codes.issue(accountId, OneTimeCodePurpose.DELETE_PROVIDER);
        emailSender.sendCode(new CodeEmail(accountId, account.getEmail(), OneTimeCodePurpose.DELETE_PROVIDER, code, account.getLanguage()));
    }

    /** Failed attempts are saved (noRollbackFor), so five wrong codes really kill the code. */
    @Override
    @Transactional(noRollbackFor = ApiException.class)
    public void delete(UUID providerId, DeleteProviderRequest request, String ip) {
        access.requireOwner(providerId);
        UUID accountId = Caller.accountId();
        rateLimiter.check("code-ip", ip, limits.codeAttemptPerIp(), limits.codeAttemptWindow());
        rateLimiter.check("code-account", accountId.toString(), limits.codeAttemptPerAccount(), limits.codeAttemptWindow());
        access.load(providerId);
        reauthenticate(accountId, request);
        remove(providerId);
        activity.record(accountId, ActorRole.OWNER, null, null, ActivityActions.PROVIDER_DELETED,
                ActivityActions.TARGET_PROVIDER, providerId, Map.of());
    }

    /** The admin's deletion (doc 23): the same steps without the owner check and re-authentication. The caller is an admin and logs it. */
    @Override
    @Transactional
    public void deleteWithoutReauthentication(UUID providerId) {
        access.load(providerId);
        remove(providerId);
    }

    private void remove(UUID providerId) {
        // Doc 07: the applications to its courses go with the provider, and the affected users are told. They are deleted
        // explicitly, before the courses (course_id is ON DELETE SET NULL, so the cascade would leave them behind).
        List<UUID> affected = applications.findAccountIdsWithApplicationsAt(providerId,
                EnumSet.of(ApplicationStatus.SUBMITTED, ApplicationStatus.IN_REVIEW, ApplicationStatus.TRYOUT_PENDING, ApplicationStatus.ACCEPTED));
        applications.deleteAllOfProvider(providerId);
        affected.forEach(applicationNotifier::providerDeleted);
        activityLog.deleteAllForProvider(providerId);
        providers.deleteProvider(providerId);
    }

    private void reauthenticate(UUID accountId, DeleteProviderRequest request) {
        Optional<AuthIdentityEntity> password = identities.findByAccount_IdAndMethod(accountId, AuthMethod.EMAIL_PASSWORD);
        if (password.isPresent()) {
            if (request == null || request.password() == null || request.password().isEmpty()) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "REAUTHENTICATION_REQUIRED",
                        "Send your current password to delete the provider.");
            }
            if (!passwords.verify(request.password(), password.get().getPasswordHash())) {
                throw new ApiException(HttpStatus.FORBIDDEN, "REAUTHENTICATION_FAILED", "The password is incorrect.");
            }
            return;
        }
        if (request == null || request.code() == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "REAUTHENTICATION_REQUIRED", "Send the code from the deletion email.");
        }
        OneTimeCodeEntity code = codes.check(accountId, OneTimeCodePurpose.DELETE_PROVIDER, request.code());
        codes.consume(code);
    }
}
