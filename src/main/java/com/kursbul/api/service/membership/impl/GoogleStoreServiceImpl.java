package com.kursbul.api.service.membership.impl;

import com.kursbul.api.client.GooglePlayClient;
import com.kursbul.api.client.GooglePlayClient.GooglePlayUnavailableException;
import com.kursbul.api.client.PlaySubscription;
import com.kursbul.api.config.RateLimitProperties;
import com.kursbul.api.config.StoreProperties;
import com.kursbul.api.dto.membership.GoogleAttachRequest;
import com.kursbul.api.dto.membership.GoogleNotificationRequest;
import com.kursbul.api.dto.membership.MembershipResponse;
import com.kursbul.api.entity.activitylog.enums.ActorRole;
import com.kursbul.api.entity.membership.ProviderMembershipEntity;
import com.kursbul.api.entity.membership.enums.MembershipSource;
import com.kursbul.api.entity.membership.enums.MembershipStatus;
import com.kursbul.api.entity.plan.PlanEntity;
import com.kursbul.api.entity.provider.ProviderEntity;
import com.kursbul.api.exception.ApiException;
import com.kursbul.api.repository.account.AccountRepository;
import com.kursbul.api.repository.membership.ProviderMembershipRepository;
import com.kursbul.api.repository.membership.StoreNotificationRepository;
import com.kursbul.api.repository.plan.PlanRepository;
import com.kursbul.api.repository.provider.ProviderRepository;
import com.kursbul.api.security.Caller;
import com.kursbul.api.security.ratelimit.RateLimiter;
import com.kursbul.api.service.activitylog.ActivityLogService;
import com.kursbul.api.service.membership.GoogleStoreService;
import com.kursbul.api.service.membership.MembershipService;
import com.kursbul.api.service.provider.support.ProviderAccess;
import com.kursbul.api.util.activitylog.ActivityActions;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Google Play purchases and Real-time developer notifications (docs/27-api-membership.md). Google's answer about a purchase token is
 * the only proof: neither the app nor a notification is believed. A row is found by the SHA-256 of the token, so the token itself is
 * never stored or logged. Google is always asked outside a database transaction.
 */
@Service
public class GoogleStoreServiceImpl implements GoogleStoreService {

    private static final Logger log = LoggerFactory.getLogger(GoogleStoreServiceImpl.class);
    private static final String SOURCE = MembershipSource.GOOGLE_PLAY.name();
    private static final int SUBSCRIPTION_REVOKED = 12;

    private final GooglePlayClient play;
    private final StoreProperties props;
    private final JsonMapper json;
    private final ProviderMembershipRepository memberships;
    private final StoreNotificationRepository notifications;
    private final PlanRepository plans;
    private final ProviderRepository providers;
    private final AccountRepository accounts;
    private final ProviderAccess access;
    private final MembershipService membershipService;
    private final ActivityLogService activity;
    private final RateLimiter rateLimiter;
    private final RateLimitProperties limits;
    private final Clock clock;
    private final TransactionTemplate txTemplate;

    public GoogleStoreServiceImpl(GooglePlayClient play, StoreProperties props, JsonMapper json, ProviderMembershipRepository memberships,
                                  StoreNotificationRepository notifications, PlanRepository plans, ProviderRepository providers,
                                  AccountRepository accounts, ProviderAccess access, MembershipService membershipService,
                                  ActivityLogService activity, RateLimiter rateLimiter, RateLimitProperties limits, Clock clock,
                                  PlatformTransactionManager txManager) {
        this.play = play;
        this.props = props;
        this.json = json;
        this.memberships = memberships;
        this.notifications = notifications;
        this.plans = plans;
        this.providers = providers;
        this.accounts = accounts;
        this.access = access;
        this.membershipService = membershipService;
        this.activity = activity;
        this.rateLimiter = rateLimiter;
        this.limits = limits;
        this.clock = clock;
        this.txTemplate = new TransactionTemplate(txManager);
    }

    // ---------------------------------------------------------------- notifications

    @Override
    public void handleNotification(GoogleNotificationRequest request, String ip) {
        rateLimiter.check("store-notify-ip", ip, limits.storeNotificationsPerIp(), Duration.ofMinutes(1));
        requireConfigured();
        JsonNode n = decode(request.message().data());
        if (!props.google().packageName().equals(n.path("packageName").asString(""))) {
            throw invalid("PACKAGE_NAME_MISMATCH", "The notification belongs to another app.");
        }
        JsonNode change = n.path("subscriptionNotification");
        JsonNode voided = n.path("voidedPurchaseNotification");
        int code = change.path("notificationType").asInt(0);
        String type = n.has("testNotification") ? "TEST" : change.isObject() ? "SUBSCRIPTION_" + code : voided.isObject() ? "VOIDED" : "OTHER";
        String token = change.isObject() ? change.path("purchaseToken").asString("") : voided.path("purchaseToken").asString("");

        // Google is asked before the notification is claimed: when it does not answer, the 503 makes Pub/Sub try again.
        Optional<PlaySubscription> found = token.isBlank() ? Optional.empty() : ask(token);

        Integer claimed = inTransaction(() -> notifications.claim(UUID.randomUUID(), SOURCE, request.message().messageId(), type, null));
        if (claimed == null || claimed == 0) {
            log.info("Google Play notification {} repeated, ignored", type);
            return;
        }
        String result;
        try {
            result = token.isBlank() ? "IGNORED_TYPE" : found.isEmpty() ? "IGNORED_UNKNOWN_TRANSACTION"
                    : inTransaction(() -> apply(type, code == SUBSCRIPTION_REVOKED, token, found.get()));
        } catch (RuntimeException e) {
            log.warn("Google Play notification {} could not be applied ({})", type, e.getClass().getSimpleName());
            result = "ERROR_NOT_APPLIED";
        }
        String finalResult = result == null ? "ERROR_NOT_APPLIED" : result;
        inTransaction(() -> notifications.setResult(SOURCE, request.message().messageId(), finalResult));
        if (finalResult.equals("APPLIED")) {
            acknowledge(token, found.get());
        }
        log.info("Google Play notification {} -> {}", type, finalResult);
    }

    private String apply(String type, boolean revoked, String token, PlaySubscription sub) {
        if (sub.testPurchase() && !props.google().allowTestPurchases()) {
            return "IGNORED_TEST_PURCHASE";
        }
        Optional<PlanEntity> plan = planOf(sub);
        if (plan.isEmpty()) {
            return "IGNORED_UNKNOWN_PRODUCT";
        }
        if (sub.expiresAt() == null || sub.state().equals("PENDING")) {
            return "IGNORED_NO_TRANSACTION"; // not paid yet; Google sends another one when it is
        }
        Instant now = clock.instant();
        MembershipStatus status = statusOf(sub, now);
        boolean running = status != MembershipStatus.EXPIRED;
        UUID providerId = parseUuid(sub.accountId());
        Optional<ProviderMembershipEntity> found = findRow(token, sub, providerId);
        ProviderMembershipEntity m;
        if (found.isPresent()) {
            m = found.get();
        } else {
            Optional<ProviderEntity> provider = providerId == null || !running ? Optional.empty() : providers.findById(providerId);
            if (provider.isEmpty()) {
                return running ? "IGNORED_NO_PROVIDER_OR_PRODUCT" : "IGNORED_UNKNOWN_TRANSACTION";
            }
            m = newRow(provider.get(), sub, now);
        }
        // No double payment: a second purchase never lands on a provider whose membership is running from another subscription.
        if (running && otherMembershipRunning(m.getProvider().getId(), m.getId())) {
            return "IGNORED_OTHER_MEMBERSHIP_ACTIVE";
        }
        MembershipStatus before = found.isPresent() ? m.getStatus() : null;
        update(m, token, sub, plan.get(), now);
        if (revoked || (type.equals("VOIDED") && !running)) {
            m.setStatus(MembershipStatus.REVOKED);
        } else if (before != MembershipStatus.REVOKED) { // only the owner's attach call lifts a REVOKED row
            m.setStatus(status);
        }
        memberships.saveAndFlush(m);
        if (m.getStatus() != before || type.equals("SUBSCRIPTION_2")) {
            activity.record(null, ActorRole.SYSTEM, m.getProvider().getId(), null, ActivityActions.MEMBERSHIP_CHANGED,
                    ActivityActions.TARGET_MEMBERSHIP, m.getId(), Map.of("type", type, "status", m.getStatus().name(), "plan", m.getPlan().getCode()));
        }
        return "APPLIED";
    }

    // ---------------------------------------------------------------- attach

    @Override
    public MembershipResponse attach(UUID providerId, GoogleAttachRequest request) {
        inTransaction(() -> {
            access.requireOwner(providerId);
            return null;
        });
        UUID accountId = Caller.accountId();
        rateLimiter.check("membership-purchase-account", accountId.toString(), limits.membershipPurchasesPerAccountPerHour(), Duration.ofHours(1));
        requireConfigured();
        String token = request.purchaseToken();
        PlaySubscription sub = ask(token).orElseThrow(() -> invalid("INVALID_PURCHASE_TOKEN", "Google Play does not know this purchase."));
        if (sub.testPurchase() && !props.google().allowTestPurchases()) {
            throw invalid("ENVIRONMENT_NOT_ALLOWED", "Test purchases are not accepted.");
        }
        if (!providerId.equals(parseUuid(sub.accountId()))) {
            throw invalid("APP_ACCOUNT_TOKEN_MISMATCH", "This purchase was not made for this provider.");
        }
        PlanEntity plan = planOf(sub).orElseThrow(() -> invalid("UNKNOWN_PRODUCT", "This product is not a Kursbul membership."));
        Instant now = clock.instant();
        MembershipStatus status = statusOf(sub, now);
        if (status == MembershipStatus.EXPIRED) {
            throw invalid("PURCHASE_NOT_ACTIVE", "This purchase is not active.");
        }
        MembershipResponse response = inTransaction(() -> save(providerId, accountId, token, sub, plan, status, now));
        acknowledge(token, sub);
        return response;
    }

    private MembershipResponse save(UUID providerId, UUID accountId, String token, PlaySubscription sub, PlanEntity plan, MembershipStatus status, Instant now) {
        ProviderEntity provider = providers.findByIdForUpdate(providerId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "PROVIDER_NOT_FOUND", "Provider not found."));
        Optional<ProviderMembershipEntity> found = findRow(token, sub, providerId);
        // Owner decision 2026-12-06: no double payment. A purchase that replaces the running one (linked token) is the same row.
        if (otherMembershipRunning(providerId, found.map(ProviderMembershipEntity::getId).orElse(null))) {
            throw new ApiException(HttpStatus.CONFLICT, "MEMBERSHIP_ALREADY_ACTIVE", "This provider already has an active membership bought elsewhere.");
        }
        ProviderMembershipEntity m;
        if (found.isPresent()) {
            m = found.get();
            UUID payer = m.getPurchasedBy() == null ? null : m.getPurchasedBy().getId();
            boolean otherPayer = payer != null && !payer.equals(accountId);
            boolean orphanedRevoked = payer == null && m.getStatus() == MembershipStatus.REVOKED;
            if (!m.getProvider().getId().equals(providerId) || otherPayer || orphanedRevoked) {
                throw alreadyUsed();
            }
        } else {
            m = newRow(provider, sub, now);
        }
        m.setPurchasedBy(accounts.getReferenceById(accountId));
        update(m, token, sub, plan, now);
        m.setStatus(status);
        try {
            memberships.saveAndFlush(m);
        } catch (DataIntegrityViolationException e) {
            throw alreadyUsed();
        }
        activity.record(accountId, ActorRole.OWNER, providerId, null, ActivityActions.MEMBERSHIP_ATTACHED, ActivityActions.TARGET_MEMBERSHIP,
                m.getId(), Map.of("plan", m.getPlan().getCode(), "status", m.getStatus().name()));
        return membershipService.get(providerId);
    }

    // ---------------------------------------------------------------- helpers

    private void requireConfigured() {
        if (!play.isConfigured()) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "STORE_NOT_CONFIGURED", "Google Play purchases are not available.");
        }
    }

    private Optional<PlaySubscription> ask(String token) {
        try {
            return play.find(token);
        } catch (GooglePlayUnavailableException e) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "STORE_UNAVAILABLE", "Google Play could not be reached. Try again.");
        }
    }

    /** Best effort: the app hands an unacknowledged purchase in again at its next start, and Google allows 3 days. */
    private void acknowledge(String token, PlaySubscription sub) {
        if (sub.acknowledged()) {
            return;
        }
        try {
            play.acknowledge(sub.productId(), token);
        } catch (GooglePlayUnavailableException e) {
            log.warn("A Google Play purchase was saved but not acknowledged yet");
        }
    }

    /** The row of this token, or (upgrade, downgrade, new sign-up) the same provider's row of the token it replaces. */
    private Optional<ProviderMembershipEntity> findRow(String token, PlaySubscription sub, UUID providerId) {
        Optional<ProviderMembershipEntity> own = memberships.findByTransaction(MembershipSource.GOOGLE_PLAY, sha256(token));
        if (own.isPresent() || sub.linkedToken() == null) {
            return own;
        }
        return memberships.findByTransaction(MembershipSource.GOOGLE_PLAY, sha256(sub.linkedToken()))
                .filter(m -> m.getProvider().getId().equals(providerId));
    }

    private static ProviderMembershipEntity newRow(ProviderEntity provider, PlaySubscription sub, Instant now) {
        ProviderMembershipEntity m = new ProviderMembershipEntity();
        m.setProvider(provider);
        m.setSource(MembershipSource.GOOGLE_PLAY);
        m.setStartsAt(sub.startsAt() == null ? now : sub.startsAt());
        return m;
    }

    private static void update(ProviderMembershipEntity m, String token, PlaySubscription sub, PlanEntity plan, Instant now) {
        m.setStoreOriginalTransactionId(sha256(token));
        m.setStoreProductId(sub.productId());
        m.setPlan(plan);
        m.setExpiresAt(sub.expiresAt());
        m.setFreeTrial(sub.freeTrial());
        m.setAutoRenew(sub.autoRenew());
        // Google moves the expiry to the end of the grace period.
        m.setGraceExpiresAt(sub.state().equals("IN_GRACE_PERIOD") ? sub.expiresAt() : null);
        m.setLastSignedAt(now);
    }

    /** A cancelled subscription runs until its paid time ends. On hold, paused, pending and expired ones give no access. */
    private static MembershipStatus statusOf(PlaySubscription sub, Instant now) {
        if (sub.expiresAt() == null || !sub.expiresAt().isAfter(now)) {
            return MembershipStatus.EXPIRED;
        }
        return switch (sub.state()) {
            case "ACTIVE", "CANCELED" -> MembershipStatus.ACTIVE;
            case "IN_GRACE_PERIOD" -> MembershipStatus.GRACE;
            default -> MembershipStatus.EXPIRED;
        };
    }

    private Optional<PlanEntity> planOf(PlaySubscription sub) {
        return props.google().planCodeOf(sub.productId()).flatMap(plans::findByCode);
    }

    private boolean otherMembershipRunning(UUID providerId, UUID exceptId) {
        return memberships.findCurrent(providerId, clock.instant(), PageRequest.of(0, 5)).stream().anyMatch(x -> !x.getId().equals(exceptId));
    }

    private JsonNode decode(String data) {
        try {
            JsonNode n = json.readTree(Base64.getDecoder().decode(data));
            if (n != null && n.isObject()) {
                return n;
            }
        } catch (IllegalArgumentException | JacksonException e) {
            // answered below
        }
        throw invalid("INVALID_NOTIFICATION", "The notification is not valid.");
    }

    private static UUID parseUuid(String value) {
        try {
            return value == null ? null : UUID.fromString(value);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private <T> T inTransaction(Supplier<T> work) {
        return txTemplate.execute(status -> work.get());
    }

    private static ApiException invalid(String code, String message) {
        return new ApiException(HttpStatus.BAD_REQUEST, code, message);
    }

    private static ApiException alreadyUsed() {
        return new ApiException(HttpStatus.CONFLICT, "PURCHASE_ALREADY_USED", "This purchase is already attached to another provider or payer.");
    }
}
