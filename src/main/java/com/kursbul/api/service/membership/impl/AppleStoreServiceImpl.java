package com.kursbul.api.service.membership.impl;

import com.kursbul.api.client.AppleSignedDataVerifier;
import com.kursbul.api.client.AppleSignedPayload;
import com.kursbul.api.client.InvalidSignedDataException;
import com.kursbul.api.config.RateLimitProperties;
import com.kursbul.api.config.StoreProperties;
import com.kursbul.api.dto.membership.AppleAttachRequest;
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
import com.kursbul.api.service.membership.AppleStoreService;
import com.kursbul.api.service.membership.MembershipService;
import com.kursbul.api.service.provider.support.ProviderAccess;
import com.kursbul.api.util.activitylog.ActivityActions;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Apple purchases and App Store Server Notifications V2 (docs/27-api-membership.md). The link between a purchase and a
 * provider is the transaction's {@code appAccountToken}, which the app sets to the provider id. A notification alone never
 * names the payer; the owner's attach call does. Nothing from a payload is logged.
 */
@Service
public class AppleStoreServiceImpl implements AppleStoreService {

    private static final Logger log = LoggerFactory.getLogger(AppleStoreServiceImpl.class);
    private static final Duration DEFAULT_GRACE = Duration.ofDays(16);
    private static final String SOURCE = MembershipSource.APP_STORE.name();
    private static final Set<String> HANDLED = Set.of("SUBSCRIBED", "DID_RENEW", "DID_CHANGE_RENEWAL_STATUS", "DID_FAIL_TO_RENEW",
            "EXPIRED", "GRACE_PERIOD_EXPIRED", "REFUND", "REVOKE", "DID_CHANGE_RENEWAL_PREF");

    private final AppleSignedDataVerifier verifier;
    private final StoreProperties props;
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

    public AppleStoreServiceImpl(AppleSignedDataVerifier verifier, StoreProperties props, ProviderMembershipRepository memberships,
                                 StoreNotificationRepository notifications, PlanRepository plans, ProviderRepository providers,
                                 AccountRepository accounts, ProviderAccess access, MembershipService membershipService,
                                 ActivityLogService activity, RateLimiter rateLimiter, RateLimitProperties limits, Clock clock,
                                 PlatformTransactionManager txManager) {
        this.txTemplate = new TransactionTemplate(txManager);
        this.verifier = verifier;
        this.props = props;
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
    }

    // ---------------------------------------------------------------- notifications

    @Override
    public void handleNotification(String signedPayload, String ip) {
        rateLimiter.check("store-notify-ip", ip, limits.storeNotificationsPerIp(), Duration.ofMinutes(1));
        StoreProperties.Apple apple = requireConfigured();
        AppleSignedPayload n = verify(signedPayload);
        String uuid = n.string("notificationUUID");
        String type = n.string("notificationType");
        String subtype = n.string("subtype");
        AppleSignedPayload data = n.object("data");
        if (uuid == null || uuid.length() > 64 || type == null || type.length() > 40 || data == null
                || (subtype != null && subtype.length() > 40)) {
            throw invalid("INVALID_NOTIFICATION", "The notification is not valid.");
        }
        checkApp(apple, data);
        // The nested signed values are verified before anything is stored, so a bad one is a 400 that Apple may retry.
        AppleSignedPayload tx = nested(data.string("signedTransactionInfo"), apple);
        AppleSignedPayload renewal = nested(data.string("signedRenewalInfo"), apple);

        // Idempotent: the same notification UUID is handled once. The claim is committed on its own, and from here on the answer
        // is always 200: anything unexpected is a result value, never an error (an error would make Apple retry for days).
        Integer claimed = inTransaction(() -> notifications.claim(UUID.randomUUID(), SOURCE, uuid, type, subtype));
        if (claimed == null || claimed == 0) {
            log.info("Apple notification {} repeated, ignored", type);
            return;
        }
        Instant signedAt = n.instant("signedDate") == null ? clock.instant() : n.instant("signedDate");
        String result;
        try {
            result = HANDLED.contains(type) ? inTransaction(() -> apply(type, subtype, tx, renewal, signedAt, apple)) : "IGNORED_TYPE";
        } catch (RuntimeException e) {
            log.warn("Apple notification {} could not be applied ({})", type, e.getClass().getSimpleName());
            result = "ERROR_NOT_APPLIED";
        }
        String finalResult = result == null ? "ERROR_NOT_APPLIED" : result;
        inTransaction(() -> notifications.setResult(SOURCE, uuid, finalResult));
        result = finalResult;
        log.info("Apple notification {} {} -> {}", type, subtype == null ? "-" : subtype, result);
    }

    private String apply(String type, String subtype, AppleSignedPayload tx, AppleSignedPayload renewal, Instant signedAt,
                         StoreProperties.Apple apple) {
        String originalId = tx == null ? null : tx.string("originalTransactionId");
        if (originalId == null || originalId.length() > 100) {
            return "IGNORED_NO_TRANSACTION";
        }
        Optional<ProviderMembershipEntity> found = memberships.findByTransaction(MembershipSource.APP_STORE, originalId);
        // An upgrade inside the subscription group (Starter to Pro) is applied at once from the signed transaction (same original
        // transaction id, new product). A downgrade only takes effect with the DID_RENEW that carries the cheaper product.
        boolean upgrade = type.equals("DID_CHANGE_RENEWAL_PREF") && "UPGRADE".equals(subtype);
        boolean buying = type.equals("SUBSCRIBED") || type.equals("DID_RENEW") || upgrade;
        if (type.equals("DID_CHANGE_RENEWAL_PREF") && !upgrade) {
            return "NOTED_RENEWAL_PREF";
        }
        // No double payment: a second purchase never lands on a provider whose membership is running from another subscription.
        if (buying) {
            UUID owner = found.isPresent() ? found.get().getProvider().getId() : parseUuid(tx.string("appAccountToken"));
            if (owner != null && otherMembershipRunning(owner, found.map(ProviderMembershipEntity::getId).orElse(null))) {
                return "IGNORED_OTHER_MEMBERSHIP_ACTIVE";
            }
        }
        ProviderMembershipEntity m;
        if (found.isPresent()) {
            m = found.get();
        } else if (buying) {
            m = createFromNotification(tx, originalId, apple);
            if (m == null) {
                return "IGNORED_NO_PROVIDER_OR_PRODUCT";
            }
        } else {
            return "IGNORED_UNKNOWN_TRANSACTION";
        }
        if (m.getLastSignedAt() != null && signedAt.isBefore(m.getLastSignedAt())) {
            return "IGNORED_STALE";
        }
        Instant now = clock.instant();
        MembershipStatus before = m.getStatus();
        boolean locked = m.getStatus() == MembershipStatus.REVOKED; // only the owner's attach call lifts a REVOKED row
        switch (type) {
            case "SUBSCRIBED", "DID_RENEW", "DID_CHANGE_RENEWAL_PREF" -> {
                String productId = tx.string("productId");
                Optional<PlanEntity> plan = planOf(apple, productId);
                if (plan.isEmpty()) {
                    return "IGNORED_UNKNOWN_PRODUCT";
                }
                Instant expires = tx.instant("expiresDate");
                if (expires == null) {
                    return "IGNORED_NO_TRANSACTION";
                }
                m.setPlan(plan.get());
                m.setStoreProductId(productId);
                m.setExpiresAt(expires);
                m.setFreeTrial(isFreeTrial(tx));
                m.setGraceExpiresAt(null);
                m.setAutoRenew(renewal == null || renewal.number("autoRenewStatus") == null || renewal.number("autoRenewStatus") == 1);
                if (!locked) {
                    m.setStatus(tx.instant("revocationDate") != null ? MembershipStatus.REVOKED
                            : expires.isAfter(now) ? MembershipStatus.ACTIVE : MembershipStatus.EXPIRED);
                }
            }
            case "DID_CHANGE_RENEWAL_STATUS" -> {
                Long flag = renewal == null ? null : renewal.number("autoRenewStatus");
                if (flag != null) {
                    m.setAutoRenew(flag == 1);
                } else if ("AUTO_RENEW_DISABLED".equals(subtype)) {
                    m.setAutoRenew(false);
                } else if ("AUTO_RENEW_ENABLED".equals(subtype)) {
                    m.setAutoRenew(true);
                }
            }
            case "DID_FAIL_TO_RENEW" -> {
                if (!locked) {
                    Instant graceEnds = renewal == null ? null : renewal.instant("gracePeriodExpiresDate");
                    if ("GRACE_PERIOD".equals(subtype)) {
                        m.setStatus(MembershipStatus.GRACE);
                        m.setGraceExpiresAt(graceEnds != null ? graceEnds : m.getExpiresAt().plus(DEFAULT_GRACE));
                    } else {
                        m.setStatus(MembershipStatus.EXPIRED);
                    }
                }
            }
            case "EXPIRED", "GRACE_PERIOD_EXPIRED" -> {
                if (!locked) {
                    m.setStatus(MembershipStatus.EXPIRED);
                    m.setGraceExpiresAt(null);
                }
            }
            case "REFUND", "REVOKE" -> m.setStatus(MembershipStatus.REVOKED);
            default -> {
                return "IGNORED_TYPE";
            }
        }
        m.setLastSignedAt(signedAt);
        memberships.saveAndFlush(m);
        if (m.getStatus() != before || buying) {
            activity.record(null, ActorRole.SYSTEM, m.getProvider().getId(), null, ActivityActions.MEMBERSHIP_CHANGED,
                    ActivityActions.TARGET_MEMBERSHIP, m.getId(), Map.of("type", type, "status", m.getStatus().name(), "plan", m.getPlan().getCode()));
        }
        return "APPLIED";
    }

    /** A new row for a purchase we only know from a notification; the payer is set later by the owner's attach call. */
    private ProviderMembershipEntity createFromNotification(AppleSignedPayload tx, String originalId, StoreProperties.Apple apple) {
        UUID providerId = parseUuid(tx.string("appAccountToken"));
        Optional<PlanEntity> plan = planOf(apple, tx.string("productId"));
        Instant expires = tx.instant("expiresDate");
        if (providerId == null || plan.isEmpty() || expires == null) {
            return null;
        }
        Optional<ProviderEntity> provider = providers.findById(providerId);
        if (provider.isEmpty()) {
            return null;
        }
        Instant start = tx.instant("originalPurchaseDate") == null ? clock.instant() : tx.instant("originalPurchaseDate");
        ProviderMembershipEntity m = new ProviderMembershipEntity();
        m.setProvider(provider.get());
        m.setPlan(plan.get());
        m.setSource(MembershipSource.APP_STORE);
        m.setStatus(MembershipStatus.EXPIRED); // set properly by the caller
        m.setStoreOriginalTransactionId(originalId);
        m.setStoreProductId(tx.string("productId"));
        m.setStartsAt(start);
        m.setExpiresAt(expires);
        m.setFreeTrial(isFreeTrial(tx));
        m.setAutoRenew(true);
        return memberships.saveAndFlush(m);
    }

    // ---------------------------------------------------------------- attach

    @Override
    @Transactional
    public MembershipResponse attach(UUID providerId, AppleAttachRequest request) {
        access.requireOwner(providerId);
        UUID accountId = Caller.accountId();
        rateLimiter.check("membership-purchase-account", accountId.toString(), limits.membershipPurchasesPerAccountPerHour(), Duration.ofHours(1));
        StoreProperties.Apple apple = requireConfigured();
        AppleSignedPayload tx = verify(request.signedTransaction());
        checkApp(apple, tx);
        if (!providerId.equals(parseUuid(tx.string("appAccountToken")))) {
            throw invalid("APP_ACCOUNT_TOKEN_MISMATCH", "This purchase was not made for this provider.");
        }
        String productId = tx.string("productId");
        Optional<PlanEntity> plan = planOf(apple, productId);
        if (plan.isEmpty()) {
            throw invalid("UNKNOWN_PRODUCT", "This product is not a Kursbul membership.");
        }
        String originalId = tx.string("originalTransactionId");
        Instant expires = tx.instant("expiresDate");
        Instant now = clock.instant();
        if (originalId == null || originalId.length() > 100 || expires == null) {
            throw invalid("INVALID_SIGNED_DATA", "The purchase is not valid.");
        }
        if (tx.instant("revocationDate") != null || !expires.isAfter(now)) {
            throw invalid("PURCHASE_NOT_ACTIVE", "This purchase is not active.");
        }
        ProviderEntity provider = providers.findByIdForUpdate(providerId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "PROVIDER_NOT_FOUND", "Provider not found."));
        Instant signedAt = tx.instant("signedDate") == null ? now : tx.instant("signedDate");

        Optional<ProviderMembershipEntity> found = memberships.findByTransaction(MembershipSource.APP_STORE, originalId);
        ProviderMembershipEntity m;
        boolean stale = false;
        // Owner decision 2026-12-06: no double payment. Another running membership (another store or another subscription) blocks;
        // an upgrade inside the same subscription (same original transaction id) is fine.
        if (otherMembershipRunning(providerId, found.map(ProviderMembershipEntity::getId).orElse(null))) {
            throw new ApiException(HttpStatus.CONFLICT, "MEMBERSHIP_ALREADY_ACTIVE", "This provider already has an active membership bought elsewhere.");
        }
        if (found.isPresent()) {
            m = found.get();
            UUID payer = m.getPurchasedBy() == null ? null : m.getPurchasedBy().getId();
            boolean otherProvider = !m.getProvider().getId().equals(providerId);
            boolean otherPayer = payer != null && !payer.equals(accountId);
            boolean orphanedRevoked = payer == null && m.getStatus() == MembershipStatus.REVOKED;
            if (otherProvider || otherPayer || orphanedRevoked) {
                throw alreadyUsed();
            }
            stale = m.getLastSignedAt() != null && signedAt.isBefore(m.getLastSignedAt());
        } else {
            m = new ProviderMembershipEntity();
            m.setProvider(provider);
            m.setSource(MembershipSource.APP_STORE);
            m.setStoreOriginalTransactionId(originalId);
            m.setAutoRenew(true);
        }
        m.setPurchasedBy(accounts.getReferenceById(accountId));
        if (!stale) {
            Instant start = tx.instant("originalPurchaseDate") == null ? now : tx.instant("originalPurchaseDate");
            m.setPlan(plan.get());
            m.setStoreProductId(productId);
            m.setStartsAt(start);
            m.setExpiresAt(expires);
            m.setFreeTrial(isFreeTrial(tx));
            m.setGraceExpiresAt(null);
            m.setStatus(MembershipStatus.ACTIVE);
            m.setLastSignedAt(signedAt);
        }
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

    private StoreProperties.Apple requireConfigured() {
        StoreProperties.Apple apple = props.apple();
        if (!apple.configured()) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "STORE_NOT_CONFIGURED", "App Store purchases are not available.");
        }
        return apple;
    }

    private AppleSignedPayload verify(String jws) {
        try {
            return verifier.verify(jws);
        } catch (InvalidSignedDataException e) {
            throw invalid("INVALID_SIGNED_DATA", "The signed data is not valid.");
        }
    }

    private AppleSignedPayload nested(String jws, StoreProperties.Apple apple) {
        if (jws == null) {
            return null;
        }
        AppleSignedPayload payload = verify(jws);
        checkApp(apple, payload);
        return payload;
    }

    /** The bundle id must be our app's and the environment one that is switched on. */
    private static void checkApp(StoreProperties.Apple apple, AppleSignedPayload payload) {
        if (!apple.bundleId().equals(payload.string("bundleId"))) {
            throw invalid("BUNDLE_ID_MISMATCH", "The purchase belongs to another app.");
        }
        if (!apple.allowsEnvironment(payload.string("environment"))) {
            throw invalid("ENVIRONMENT_NOT_ALLOWED", "This App Store environment is not accepted.");
        }
    }

    /**
     * The transaction is the free trial of its plan (doc 27): Apple's introductory offer of the free-trial kind. `offerDiscountType`
     * FREE_TRIAL says it directly; an older payload has only `offerType` 1 (introductory) with a price of 0.
     */
    static boolean isFreeTrial(AppleSignedPayload tx) {
        if (tx == null) {
            return false;
        }
        if ("FREE_TRIAL".equals(tx.string("offerDiscountType"))) {
            return true;
        }
        Long offerType = tx.number("offerType");
        Long price = tx.number("price");
        return offerType != null && offerType == 1L && price != null && price == 0L;
    }

    private Optional<PlanEntity> planOf(StoreProperties.Apple apple, String productId) {
        return apple.planCodeOf(productId).flatMap(plans::findByCode);
    }

    private static UUID parseUuid(String value) {
        if (value == null) {
            return null;
        }
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static ApiException invalid(String code, String message) {
        return new ApiException(HttpStatus.BAD_REQUEST, code, message);
    }

    /** True when the provider has an ACTIVE or GRACE membership other than {@code exceptId} (a row of another store or subscription). */
    private boolean otherMembershipRunning(UUID providerId, UUID exceptId) {
        return memberships.findCurrent(providerId, clock.instant(), PageRequest.of(0, 5)).stream()
                .anyMatch(x -> !x.getId().equals(exceptId));
    }

    private <T> T inTransaction(java.util.function.Supplier<T> work) {
        return txTemplate.execute(status -> work.get());
    }

    private static ApiException alreadyUsed() {
        return new ApiException(HttpStatus.CONFLICT, "PURCHASE_ALREADY_USED", "This purchase is already attached to another provider or payer.");
    }
}
