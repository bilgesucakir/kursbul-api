package com.kursbul.api.service.provider.impl;

import com.kursbul.api.config.RateLimitProperties;
import com.kursbul.api.dto.provider.InvitationRequest;
import com.kursbul.api.dto.provider.InvitationResponse;
import com.kursbul.api.dto.provider.ProviderResponse;
import com.kursbul.api.entity.account.AccountEntity;
import com.kursbul.api.entity.activitylog.enums.ActorRole;
import com.kursbul.api.entity.provider.ProviderEntity;
import com.kursbul.api.entity.provider.ProviderInvitationEntity;
import com.kursbul.api.entity.provider.ProviderMemberEntity;
import com.kursbul.api.entity.provider.ProviderMemberId;
import com.kursbul.api.entity.provider.enums.ProviderMemberRole;
import com.kursbul.api.exception.ApiException;
import com.kursbul.api.mail.EmailSender;
import com.kursbul.api.mail.ProviderInvitationEmail;
import com.kursbul.api.repository.account.AccountRepository;
import com.kursbul.api.repository.provider.ProviderInvitationRepository;
import com.kursbul.api.repository.provider.ProviderMemberRepository;
import com.kursbul.api.repository.provider.ProviderRepository;
import com.kursbul.api.security.Caller;
import com.kursbul.api.security.ratelimit.RateLimiter;
import com.kursbul.api.service.activitylog.ActivityLogService;
import com.kursbul.api.service.membership.EntitlementService;
import com.kursbul.api.service.provider.ProviderInvitationService;
import com.kursbul.api.service.provider.ProviderService;
import com.kursbul.api.service.provider.support.ProviderAccess;
import com.kursbul.api.util.Text;
import com.kursbul.api.util.TokenHasher;
import com.kursbul.api.util.activitylog.ActivityActions;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Manager invitations (doc 15). An owner invites an email address with a role; the raw token (32 random bytes) goes
 * only into the email, the database keeps its HMAC hash. The invitee, logged in with the account that has that email,
 * accepts with the token. Invites last 7 days and can be revoked. Inviting the same email again replaces the open invite.
 */
@Service
public class ProviderInvitationServiceImpl implements ProviderInvitationService {

    public static final Duration TTL = Duration.ofDays(7);
    static final String HASH_PURPOSE = "provider-invitation";
    private static final int MAX_OPEN_INVITATIONS = 50;
    private static final SecureRandom RANDOM = new SecureRandom();

    private final ProviderInvitationRepository invitations;
    private final ProviderMemberRepository members;
    private final ProviderRepository providers;
    private final AccountRepository accounts;
    private final ProviderAccess access;
    private final ProviderService providerService;
    private final ActivityLogService activity;
    private final EmailSender emailSender;
    private final TokenHasher hasher;
    private final RateLimiter rateLimiter;
    private final RateLimitProperties limits;
    private final EntityManager em;
    private final Clock clock;
    private final EntitlementService entitlements;

    public ProviderInvitationServiceImpl(ProviderInvitationRepository invitations, ProviderMemberRepository members,
                                         ProviderRepository providers, AccountRepository accounts, ProviderAccess access,
                                         ProviderService providerService, ActivityLogService activity, EmailSender emailSender,
                                         TokenHasher hasher, RateLimiter rateLimiter, RateLimitProperties limits, EntityManager em,
                                         Clock clock, EntitlementService entitlements) {
        this.entitlements = entitlements;
        this.invitations = invitations;
        this.members = members;
        this.providers = providers;
        this.accounts = accounts;
        this.access = access;
        this.providerService = providerService;
        this.activity = activity;
        this.emailSender = emailSender;
        this.hasher = hasher;
        this.rateLimiter = rateLimiter;
        this.limits = limits;
        this.em = em;
        this.clock = clock;
    }

    @Override
    @Transactional
    public InvitationResponse invite(UUID providerId, InvitationRequest req) {
        access.requireOwnerOrAdmin(providerId);
        ProviderEntity provider = access.load(providerId);
        String email = Text.normalizeEmail(req.email());
        // Limits on the sender (this provider) and on the recipient, so the endpoint cannot flood an inbox.
        rateLimiter.check("invite-provider", providerId.toString(), limits.resendPerIp(), limits.resendWindow());
        rateLimiter.check("invite-recipient", email, limits.resendPerAccount(), limits.resendWindow());

        Instant now = clock.instant();
        invitations.findPendingByEmail(providerId, email).ifPresent(old -> {
            old.setRevokedAt(now); // the new invite replaces it (this is also how an invite is sent again)
            invitations.saveAndFlush(old);
        });
        // The plan limit counts managers and open invitations together (doc 27). Does nothing while enforcement is off.
        entitlements.requireBelowLimit(providerId, com.kursbul.api.entity.plan.enums.FeatureKey.MAX_MANAGERS,
                members.countMembers(providerId) + invitations.countOpen(providerId, now));
        if (invitations.countOpen(providerId, now) >= MAX_OPEN_INVITATIONS) {
            throw new ApiException(HttpStatus.CONFLICT, "TOO_MANY_INVITATIONS", "Too many open invitations. Revoke some first.");
        }

        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        ProviderInvitationEntity inv = new ProviderInvitationEntity();
        inv.setProvider(provider);
        inv.setEmail(email);
        inv.setRole(req.role());
        inv.setTokenHash(hasher.hash(HASH_PURPOSE, token));
        inv.setInvitedBy(accounts.getReferenceById(Caller.accountId()));
        inv.setExpiresAt(now.plus(TTL));
        invitations.saveAndFlush(inv);

        activity.record(Caller.accountId(), access.actorRole(providerId), providerId, null, ActivityActions.MEMBER_INVITED,
                ActivityActions.TARGET_INVITATION, inv.getId(), Map.of("role", req.role().name()));
        emailSender.sendProviderInvitation(new ProviderInvitationEmail(providerId, email, provider.getName(), req.role(), token,
                (int) TTL.toDays(), accounts.findByEmail(email).map(AccountEntity::getLanguage).orElse(null)));
        return toResponse(inv);
    }

    /** Open invitations: not accepted, not revoked, not expired. */
    @Override
    @Transactional(readOnly = true)
    public List<InvitationResponse> list(UUID providerId) {
        access.requireOwnerOrAdmin(providerId);
        access.load(providerId);
        Instant now = clock.instant();
        return invitations.findPending(providerId).stream().filter(i -> i.getExpiresAt().isAfter(now)).map(this::toResponse).toList();
    }

    @Override
    @Transactional
    public void revoke(UUID providerId, UUID invitationId) {
        access.requireOwnerOrAdmin(providerId);
        ProviderInvitationEntity inv = invitations.findByIdAndProvider_Id(invitationId, providerId)
                .filter(i -> i.getAcceptedAt() == null && i.getRevokedAt() == null)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "INVITATION_NOT_FOUND", "Invitation not found."));
        inv.setRevokedAt(clock.instant());
        activity.record(Caller.accountId(), access.actorRole(providerId), providerId, null, ActivityActions.INVITATION_REVOKED,
                ActivityActions.TARGET_INVITATION, inv.getId(), null);
    }

    /**
     * The caller (a verified PROVIDER_MANAGER, checked by the controller) joins the provider. The account's email must
     * equal the invited email. Unknown, expired, revoked and used tokens all give the same 400 INVALID_INVITATION.
     */
    @Override
    @Transactional
    public ProviderResponse accept(String token, String ip) {
        UUID accountId = Caller.accountId();
        rateLimiter.check("invite-accept-ip", ip, limits.codeAttemptPerIp(), limits.codeAttemptWindow());
        rateLimiter.check("invite-accept-account", accountId.toString(), limits.codeAttemptPerAccount(), limits.codeAttemptWindow());

        Instant now = clock.instant();
        ProviderInvitationEntity inv = invitations.findByTokenHash(hasher.hash(HASH_PURPOSE, token.trim()))
                .filter(i -> i.getAcceptedAt() == null && i.getRevokedAt() == null && i.getExpiresAt().isAfter(now))
                .orElseThrow(() -> new ApiException(HttpStatus.BAD_REQUEST, "INVALID_INVITATION",
                        "The invitation is not valid. It may have expired, been revoked or been used."));
        AccountEntity account = accounts.findById(accountId)
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "UNAUTHENTICATED", "Authentication is required."));
        if (!account.getEmail().equalsIgnoreCase(inv.getEmail())) {
            throw new ApiException(HttpStatus.FORBIDDEN, "INVITATION_EMAIL_MISMATCH",
                    "This invitation was sent to another email address. Log in with the invited account.");
        }
        UUID providerId = inv.getProvider().getId();
        providers.findByIdForUpdate(providerId)
                .orElseThrow(() -> new ApiException(HttpStatus.BAD_REQUEST, "INVALID_INVITATION", "The invitation is not valid."));
        if (members.findByAccountId(accountId).isPresent()) {
            throw new ApiException(HttpStatus.CONFLICT, "ALREADY_PROVIDER_MEMBER",
                    "This account already manages a provider. An account can manage only one.");
        }

        ProviderMemberEntity member = new ProviderMemberEntity();
        member.setId(new ProviderMemberId(providerId, accountId));
        member.setProvider(inv.getProvider());
        member.setAccount(account);
        member.setRole(inv.getRole());
        em.persist(member);
        inv.setAcceptedAt(now);
        try {
            em.flush();
        } catch (PersistenceException e) {
            throw new ApiException(HttpStatus.CONFLICT, "ALREADY_PROVIDER_MEMBER",
                    "This account already manages a provider. An account can manage only one.");
        }
        activity.record(accountId, inv.getRole() == ProviderMemberRole.OWNER ? ActorRole.OWNER : ActorRole.STAFF, providerId,
                accountId, ActivityActions.MEMBER_JOINED, ActivityActions.TARGET_MEMBER, accountId,
                Map.of("role", inv.getRole().name()));
        return providerService.get(providerId);
    }

    private InvitationResponse toResponse(ProviderInvitationEntity i) {
        return new InvitationResponse(i.getId(), i.getEmail(), i.getRole(), i.getExpiresAt(), i.getCreatedAt());
    }
}
