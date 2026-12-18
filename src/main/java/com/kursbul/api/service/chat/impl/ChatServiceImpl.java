package com.kursbul.api.service.chat.impl;

import com.kursbul.api.config.RateLimitProperties;
import com.kursbul.api.dto.chat.ConversationListSort;
import com.kursbul.api.dto.chat.ConversationResponse;
import com.kursbul.api.dto.chat.LastEventResponse;
import com.kursbul.api.dto.chat.LastMessageResponse;
import com.kursbul.api.dto.chat.MessageListResponse;
import com.kursbul.api.dto.chat.MessageEventResponse;
import com.kursbul.api.dto.chat.MessageResponse;
import com.kursbul.api.dto.chat.ProviderConversationResponse;
import com.kursbul.api.dto.chat.SendMessageRequest;
import com.kursbul.api.dto.chat.StartConversationRequest;
import com.kursbul.api.dto.chat.StartFromApplicationRequest;
import com.kursbul.api.dto.common.PageResponse;
import com.kursbul.api.entity.account.AccountEntity;
import com.kursbul.api.entity.account.enums.AccountStatus;
import com.kursbul.api.entity.activitylog.enums.ActorRole;
import com.kursbul.api.entity.application.ApplicationEntity;
import com.kursbul.api.entity.application.enums.ApplicationStatus;
import com.kursbul.api.entity.chat.ConversationEntity;
import com.kursbul.api.entity.chat.MessageEntity;
import com.kursbul.api.entity.chat.enums.ChatSide;
import com.kursbul.api.entity.chat.enums.MessageKind;
import com.kursbul.api.entity.course.CourseEntity;
import com.kursbul.api.exception.ApiException;
import com.kursbul.api.repository.account.AccountRepository;
import com.kursbul.api.repository.application.ApplicationRepository;
import com.kursbul.api.repository.chat.ConversationReadStateRepository;
import com.kursbul.api.repository.chat.ConversationRepository;
import com.kursbul.api.repository.chat.MessageRepository;
import com.kursbul.api.repository.course.CourseRepository;
import com.kursbul.api.repository.notification.NotificationRepository;
import com.kursbul.api.repository.provider.ProviderMemberRepository;
import com.kursbul.api.repository.provider.ProviderRepository;
import com.kursbul.api.security.Caller;
import com.kursbul.api.security.ratelimit.RateLimiter;
import com.kursbul.api.service.activitylog.ActivityLogService;
import com.kursbul.api.service.chat.ChatService;
import com.kursbul.api.service.chat.support.ChatNotifier;
import com.kursbul.api.service.image.support.ImageViews;
import com.kursbul.api.service.provider.support.ProviderAccess;
import com.kursbul.api.service.search.support.PublicVisibilityChecker;
import com.kursbul.api.util.SortSupport;
import com.kursbul.api.util.activitylog.ActivityActions;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.Order;
import jakarta.persistence.criteria.Path;
import jakarta.persistence.criteria.Root;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Chat (doc 21): one thread per provider and user account, REST and polling. Both sides share the same core; they differ
 * in how a thread is found and who may start one. The controllers do the gate ({@code @access.isSelf} for the user,
 * {@code @access.isProviderMember} for the provider's managers, admins get 403), and every thread is looked up together
 * with its side (the account of the path or the provider of the path), so another side's thread is a 404.
 * Message text is never logged, never put in the activity log and never put in a notification.
 */
@Service
public class ChatServiceImpl implements ChatService {

    /** A provider can start a thread from an application in these statuses only (doc 06). */
    private static final Set<ApplicationStatus> ACTIVE_APPLICATION = EnumSet.of(ApplicationStatus.SUBMITTED, ApplicationStatus.IN_REVIEW,
            ApplicationStatus.TRYOUT_PENDING, ApplicationStatus.ACCEPTED);
    private static final Sort NEWEST_ACTIVITY = Sort.by(Sort.Order.desc("lastMessageAt").nullsLast(), Sort.Order.desc("id"));

    /** Threads without a message come last in both directions: 1 for no message, 0 otherwise. */
    private static jakarta.persistence.criteria.Expression<Integer> nullRank(Root<ConversationEntity> root, CriteriaBuilder cb) {
        return cb.<Integer>selectCase().when(cb.isNull(root.get("lastMessageAt")), 1).otherwise(0);
    }

    /** The fixed whitelist of the provider's thread list (doc 21); the last orders are tie breakers so a page never repeats or skips a row. */
    private static List<Order> listOrder(ConversationListSort sort, Root<ConversationEntity> root, CriteriaBuilder cb) {
        ConversationListSort s = sort == null ? ConversationListSort.NEWEST : sort;
        Path<Instant> last = root.get("lastMessageAt");
        Path<String> first = root.get("userAccount").get("firstName");
        Path<String> family = root.get("userAccount").get("lastName");
        return switch (s) {
            case NEWEST -> List.of(cb.asc(nullRank(root, cb)), cb.desc(last), cb.desc(root.get("id")));
            case OLDEST -> List.of(cb.asc(nullRank(root, cb)), cb.asc(last), cb.asc(root.get("id")));
            case NAME_ASC -> List.of(cb.asc(SortSupport.fold(cb, first)), cb.asc(SortSupport.fold(cb, family)), cb.asc(first), cb.asc(family),
                    cb.asc(root.get("id")));
            case NAME_DESC -> List.of(cb.desc(SortSupport.fold(cb, first)), cb.desc(SortSupport.fold(cb, family)), cb.desc(first), cb.desc(family),
                    cb.desc(root.get("id")));
        };
    }
    private static final Duration MINUTE = Duration.ofMinutes(1);
    private static final Duration DAY = Duration.ofHours(24);
    private static final int PREVIEW_CHARS = 100;

    private final ConversationRepository conversations;
    private final MessageRepository messages;
    private final ConversationReadStateRepository readStates;
    private final NotificationRepository notifications;
    private final ApplicationRepository applications;
    private final AccountRepository accounts;
    private final ProviderRepository providers;
    private final ProviderMemberRepository members;
    private final CourseRepository courses;
    private final PublicVisibilityChecker visibility;
    private final ProviderAccess access;
    private final ChatNotifier notifier;
    private final ImageViews imageViews;
    private final ActivityLogService activity;
    private final RateLimiter rateLimiter;
    private final RateLimitProperties limits;
    private final Clock clock;

    public ChatServiceImpl(ConversationRepository conversations, MessageRepository messages, ConversationReadStateRepository readStates,
                           NotificationRepository notifications, ApplicationRepository applications, AccountRepository accounts,
                           ProviderRepository providers, ProviderMemberRepository members, CourseRepository courses,
                           PublicVisibilityChecker visibility, ProviderAccess access, ChatNotifier notifier, ImageViews imageViews, ActivityLogService activity,
                           RateLimiter rateLimiter, RateLimitProperties limits, Clock clock) {
        this.conversations = conversations;
        this.messages = messages;
        this.readStates = readStates;
        this.notifications = notifications;
        this.applications = applications;
        this.accounts = accounts;
        this.providers = providers;
        this.members = members;
        this.courses = courses;
        this.visibility = visibility;
        this.access = access;
        this.notifier = notifier;
        this.imageViews = imageViews;
        this.activity = activity;
        this.rateLimiter = rateLimiter;
        this.limits = limits;
        this.clock = clock;
    }

    // ================================================================ user side

    /** Starts the thread with a public provider (from its page or a course page), or reuses it, and sends the first message. */
    @Override
    @Transactional
    public Started<ConversationResponse> startAsUser(UUID accountId, StartConversationRequest req) {
        UUID providerId = req.providerId();
        // Hidden and missing look the same (404), like everywhere on the public side.
        if (!visibility.providerIsPublic(providerId)) {
            throw new ApiException(HttpStatus.NOT_FOUND, "PROVIDER_NOT_FOUND", "Provider not found.");
        }
        CourseEntity course = publicCourseOf(req.courseId(), providerId);
        if (members.isMember(providerId, accountId)) {
            throw new ApiException(HttpStatus.CONFLICT, "OWN_PROVIDER", "You cannot message a provider you manage.");
        }
        ConversationEntity c = conversations.findByProvider_IdAndUserAccount_Id(providerId, accountId).orElse(null);
        boolean created = c == null;
        if (created) {
            limitStarts(accountId);
            c = newThread(providerId, accountId, ChatSide.USER, course);
        }
        send(c, ChatSide.USER, accountId, ActorRole.USER, req.body(), course);
        if (created) {
            record(accountId, ActorRole.USER, c, ActivityActions.CONVERSATION_STARTED, ActivityActions.TARGET_CONVERSATION, c.getId(), Map.of("startedBy", "USER"));
        }
        return new Started<>(userResponses(List.of(c), accountId).get(0), created);
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<ConversationResponse> listForUser(UUID accountId, int page, int size) {
        Page<ConversationEntity> result = conversations.findByUserAccount_Id(accountId, PageRequest.of(page, size, NEWEST_ACTIVITY));
        return page(result, userResponses(result.getContent(), accountId));
    }

    @Override
    @Transactional(readOnly = true)
    public ConversationResponse getForUser(UUID accountId, UUID conversationId) {
        return userResponses(List.of(ofUser(accountId, conversationId)), accountId).get(0);
    }

    @Override
    @Transactional(readOnly = true)
    public MessageListResponse messagesForUser(UUID accountId, UUID conversationId, UUID before, UUID after, int size) {
        return messageList(ofUser(accountId, conversationId), ChatSide.USER, before, after, size);
    }

    @Override
    @Transactional
    public MessageResponse sendAsUser(UUID accountId, UUID conversationId, SendMessageRequest req) {
        ConversationEntity c = ofUser(accountId, conversationId);
        CourseEntity course = publicCourseOf(req.courseId(), c.getProvider().getId());
        MessageEntity m = send(c, ChatSide.USER, accountId, ActorRole.USER, req.body(), course);
        return message(m, ChatSide.USER, c);
    }

    @Override
    @Transactional
    public ConversationResponse markReadAsUser(UUID accountId, UUID conversationId) {
        ConversationEntity c = ofUser(accountId, conversationId);
        markRead(c, accountId);
        return userResponses(List.of(c), accountId).get(0);
    }

    @Override
    @Transactional
    public ConversationResponse blockAsUser(UUID accountId, UUID conversationId) {
        ConversationEntity c = ofUser(accountId, conversationId);
        if (c.getUserBlockedAt() == null) {
            c.setUserBlockedAt(now());
            conversations.saveAndFlush(c);
            record(accountId, ActorRole.USER, c, ActivityActions.CONVERSATION_BLOCKED, ActivityActions.TARGET_CONVERSATION, c.getId(), Map.of("side", "USER"));
        }
        return userResponses(List.of(c), accountId).get(0);
    }

    /** Only clears the user's own block: a block by the provider stays. */
    @Override
    @Transactional
    public ConversationResponse unblockAsUser(UUID accountId, UUID conversationId) {
        ConversationEntity c = ofUser(accountId, conversationId);
        if (c.getUserBlockedAt() != null) {
            c.setUserBlockedAt(null);
            conversations.saveAndFlush(c);
            record(accountId, ActorRole.USER, c, ActivityActions.CONVERSATION_UNBLOCKED, ActivityActions.TARGET_CONVERSATION, c.getId(), Map.of("side", "USER"));
        }
        return userResponses(List.of(c), accountId).get(0);
    }

    // ================================================================ provider side

    /**
     * Starts the thread with the account behind an application of this provider, or reuses it, and sends the first
     * message. A NEW thread needs an active application (SUBMITTED, IN_REVIEW, TRYOUT_PENDING, ACCEPTED); an existing
     * thread is reused whatever the status of the application is. The client never sends an account id.
     */
    @Override
    @Transactional
    public Started<ProviderConversationResponse> startFromApplication(UUID providerId, UUID applicationId, StartFromApplicationRequest req) {
        ApplicationEntity a = applications.findByIdAndCourse_Provider_Id(applicationId, providerId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "APPLICATION_NOT_FOUND", "Application not found."));
        UUID userId = a.getAccount().getId();
        UUID me = Caller.accountId();
        ConversationEntity c = conversations.findByProvider_IdAndUserAccount_Id(providerId, userId).orElse(null);
        boolean created = c == null;
        if (created) {
            if (!ACTIVE_APPLICATION.contains(a.getStatus())) {
                throw new ApiException(HttpStatus.CONFLICT, "APPLICATION_NOT_ACTIVE",
                        "A chat can only be started while the application is active. The user can write first, or apply again.");
            }
            if (a.getAccount().getStatus() != AccountStatus.ACTIVE) {
                throw new ApiException(HttpStatus.NOT_FOUND, "APPLICATION_NOT_FOUND", "Application not found.");
            }
            limitStarts(me);
            c = newThread(providerId, userId, ChatSide.PROVIDER, a.getCourse());
        }
        ActorRole role = access.actorRole(providerId);
        send(c, ChatSide.PROVIDER, me, role, req.body(), null);
        if (created) {
            record(me, role, c, ActivityActions.CONVERSATION_STARTED, ActivityActions.TARGET_CONVERSATION, c.getId(), Map.of("startedBy", "PROVIDER"));
        }
        return new Started<>(providerResponses(List.of(c)).get(0), created);
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<ProviderConversationResponse> listForProvider(UUID providerId, ConversationListSort sort, int page, int size) {
        Specification<ConversationEntity> spec = (root, q, cb) -> {
            if (SortSupport.isRowQuery(q)) {
                q.orderBy(listOrder(sort, root, cb));
            }
            return cb.equal(root.get("provider").get("id"), providerId);
        };
        Page<ConversationEntity> result = conversations.findAll(spec, PageRequest.of(page, size));
        return page(result, providerResponses(result.getContent()));
    }

    @Override
    @Transactional(readOnly = true)
    public ProviderConversationResponse getForProvider(UUID providerId, UUID conversationId) {
        return providerResponses(List.of(ofProvider(providerId, conversationId))).get(0);
    }

    @Override
    @Transactional(readOnly = true)
    public MessageListResponse messagesForProvider(UUID providerId, UUID conversationId, UUID before, UUID after, int size) {
        return messageList(ofProvider(providerId, conversationId), ChatSide.PROVIDER, before, after, size);
    }

    @Override
    @Transactional
    public MessageResponse sendAsProvider(UUID providerId, UUID conversationId, SendMessageRequest req) {
        ConversationEntity c = ofProvider(providerId, conversationId);
        CourseEntity course = publicCourseOf(req.courseId(), providerId);
        MessageEntity m = send(c, ChatSide.PROVIDER, Caller.accountId(), access.actorRole(providerId), req.body(), course);
        return message(m, ChatSide.PROVIDER, c);
    }

    @Override
    @Transactional
    public ProviderConversationResponse markReadAsProvider(UUID providerId, UUID conversationId) {
        ConversationEntity c = ofProvider(providerId, conversationId);
        markReadForProvider(c);
        return providerResponses(List.of(c)).get(0);
    }

    @Override
    @Transactional
    public ProviderConversationResponse blockAsProvider(UUID providerId, UUID conversationId) {
        ConversationEntity c = ofProvider(providerId, conversationId);
        if (c.getProviderBlockedAt() == null) {
            c.setProviderBlockedAt(now());
            conversations.saveAndFlush(c);
            record(Caller.accountId(), access.actorRole(providerId), c, ActivityActions.CONVERSATION_BLOCKED, ActivityActions.TARGET_CONVERSATION, c.getId(),
                    Map.of("side", "PROVIDER"));
        }
        return providerResponses(List.of(c)).get(0);
    }

    /** Only clears the provider's own block: a block by the user stays. */
    @Override
    @Transactional
    public ProviderConversationResponse unblockAsProvider(UUID providerId, UUID conversationId) {
        ConversationEntity c = ofProvider(providerId, conversationId);
        if (c.getProviderBlockedAt() != null) {
            c.setProviderBlockedAt(null);
            conversations.saveAndFlush(c);
            record(Caller.accountId(), access.actorRole(providerId), c, ActivityActions.CONVERSATION_UNBLOCKED, ActivityActions.TARGET_CONVERSATION, c.getId(),
                    Map.of("side", "PROVIDER"));
        }
        return providerResponses(List.of(c)).get(0);
    }

    // ================================================================ the shared core

    private ConversationEntity ofUser(UUID accountId, UUID conversationId) {
        return conversations.findByIdAndUserAccount_Id(conversationId, accountId).orElseThrow(ChatServiceImpl::notFound);
    }

    private ConversationEntity ofProvider(UUID providerId, UUID conversationId) {
        return conversations.findByIdAndProvider_Id(conversationId, providerId).orElseThrow(ChatServiceImpl::notFound);
    }

    private static ApiException notFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "CONVERSATION_NOT_FOUND", "Conversation not found.");
    }

    /** A course tag must be a public course of this provider (else the same 404 as a missing course). Null stays null. */
    private CourseEntity publicCourseOf(UUID courseId, UUID providerId) {
        if (courseId == null) {
            return null;
        }
        if (!visibility.courseIsPublicOf(courseId, providerId)) {
            throw new ApiException(HttpStatus.NOT_FOUND, "COURSE_NOT_FOUND", "Course not found.");
        }
        return courses.getReferenceById(courseId);
    }

    private void limitStarts(UUID accountId) {
        try {
            rateLimiter.check("chat-start-day", accountId.toString(), limits.chatStartsPerAccountPerDay(), DAY);
        } catch (ApiException e) {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "CHAT_START_LIMIT_REACHED",
                    "You have started too many conversations today. Try again later.", e.getRetryAfterSeconds());
        }
    }

    private ConversationEntity newThread(UUID providerId, UUID userId, ChatSide startedBy, CourseEntity course) {
        ConversationEntity c = new ConversationEntity();
        c.setProvider(providers.getReferenceById(providerId));
        c.setUserAccount(accounts.getReferenceById(userId));
        c.setStartedBy(startedBy);
        c.setCourse(course);
        try {
            conversations.saveAndFlush(c);
        } catch (DataIntegrityViolationException e) {
            // Two requests started the same thread at once: the unique key let one in.
            throw new ApiException(HttpStatus.CONFLICT, "CONVERSATION_EXISTS", "The conversation was just started. Try again.");
        }
        return c;
    }

    /**
     * Saves one message and does everything around it: blocked and inactive checks, the sending limits, the thread's
     * last-message time and course, the sender's read mark, the activity log (names only) and the notice for the other side.
     */
    private MessageEntity send(ConversationEntity c, ChatSide side, UUID senderId, ActorRole role, String rawBody, CourseEntity course) {
        if (c.getUserBlockedAt() != null || c.getProviderBlockedAt() != null) {
            throw new ApiException(HttpStatus.CONFLICT, "CONVERSATION_BLOCKED", "This conversation is blocked. Nobody can send messages in it.");
        }
        if (!Boolean.TRUE.equals(c.getProvider().getActive())) {
            throw new ApiException(HttpStatus.CONFLICT, "CONVERSATION_UNAVAILABLE", "This conversation is not available now.");
        }
        String body = rawBody == null ? "" : rawBody.trim();
        if (body.isEmpty() || body.length() > 2000) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "The message must have 1 to 2000 characters.");
        }
        limitSending(senderId);

        MessageEntity m = new MessageEntity();
        m.setConversation(c);
        m.setSenderAccount(accounts.getReferenceById(senderId));
        m.setSenderSide(side);
        m.setBody(body);
        m.setCourse(course);
        messages.saveAndFlush(m);

        c.setLastMessageAt(m.getCreatedAt().truncatedTo(ChronoUnit.MICROS));
        if (course != null) {
            c.setCourse(course);
        }
        conversations.saveAndFlush(c);
        // Sending is reading: the sender has seen the thread up to their own message. On the provider side the one shared mark moves,
        // so a reply by one manager clears the thread for every manager.
        Instant sentAt = m.getCreatedAt().truncatedTo(ChronoUnit.MICROS);
        if (side == ChatSide.PROVIDER) {
            conversations.markReadByProvider(c.getId(), sentAt);
            notifications.markMessageNoticesReadForProvider(c.getProvider().getId(), c.getId().toString(), now());
        } else {
            readStates.markReadUpTo(c.getId(), senderId, sentAt);
            notifications.markMessageNoticesRead(senderId, c.getId().toString(), now());
        }

        Map<String, Object> details = new LinkedHashMap<>();
        details.put("conversationId", c.getId().toString());
        details.put("side", side.name());
        record(senderId, role, c, ActivityActions.MESSAGE_SENT, ActivityActions.TARGET_MESSAGE, m.getId(), details);
        notifier.newMessage(c, side);
        return m;
    }

    private void limitSending(UUID senderId) {
        rateLimiter.check("chat-send-minute", senderId.toString(), limits.chatMessagesPerAccountPerMinute(), MINUTE);
        rateLimiter.check("chat-send-day", senderId.toString(), limits.chatMessagesPerAccountPerDay(), DAY);
    }

    /**
     * The provider side reads a thread: the ONE read mark of the whole provider moves to now (forward only) and the unread notices of
     * the thread are read for every manager. Nobody is stored as "who read" (doc 21).
     */
    private void markReadForProvider(ConversationEntity c) {
        Instant now = now();
        conversations.markReadByProvider(c.getId(), now);
        notifications.markMessageNoticesReadForProvider(c.getProvider().getId(), c.getId().toString(), now);
    }

    /** Reading the thread: the read mark moves to now and the account's unread notices for this thread are read too. */
    private void markRead(ConversationEntity c, UUID accountId) {
        Instant now = now();
        readStates.markReadUpTo(c.getId(), accountId, now);
        notifications.markMessageNoticesRead(accountId, c.getId().toString(), now);
    }

    private void record(UUID actor, ActorRole role, ConversationEntity c, String action, String targetType, UUID targetId, Map<String, Object> details) {
        activity.record(actor, role, c.getProvider().getId(), c.getUserAccount().getId(), action, targetType, targetId, details);
    }

    /** The database keeps microseconds: use the same precision so the answer equals what is read later. */
    private Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }

    // ---------------------------------------------------------------- messages (paging and polling)

    private MessageListResponse messageList(ConversationEntity c, ChatSide viewer, UUID before, UUID after, int size) {
        if (before != null && after != null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "Send either before or after, not both.");
        }
        PageRequest probe = PageRequest.of(0, size + 1);
        List<MessageEntity> rows;
        if (after != null) {
            MessageEntity cursor = cursor(c, after);
            rows = messages.newerThan(c.getId(), cursor.getCreatedAt(), cursor.getId(), probe);
        } else if (before != null) {
            MessageEntity cursor = cursor(c, before);
            rows = new ArrayList<>(messages.olderThan(c.getId(), cursor.getCreatedAt(), cursor.getId(), probe));
        } else {
            rows = new ArrayList<>(messages.latest(c.getId(), probe));
        }
        boolean hasMore = rows.size() > size;
        List<MessageEntity> page = new ArrayList<>(hasMore ? rows.subList(0, size) : rows);
        if (after == null) {
            Collections.reverse(page); // fetched newest first, shown oldest first
        }
        return new MessageListResponse(page.stream().map(m -> message(m, viewer, c)).toList(), hasMore);
    }

    private MessageEntity cursor(ConversationEntity c, UUID messageId) {
        return messages.findByIdAndConversation_Id(messageId, c.getId())
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "MESSAGE_NOT_FOUND", "Message not found."));
    }

    private static MessageResponse message(MessageEntity m, ChatSide viewer, ConversationEntity c) {
        if (m.getKind() == MessageKind.APPLICATION_EVENT) {
            // A step line: nobody wrote it, so no sender name and no body; the side is the side that caused the step.
            boolean tryout = m.getEventStatus() == com.kursbul.api.entity.application.enums.ApplicationStatus.TRYOUT_PENDING;
            MessageEventResponse event = new MessageEventResponse(m.getApplicationId(), m.getEventStatus(),
                    m.getCourse() == null ? null : m.getCourse().getId(), m.getEventCourseName(),
                    tryout ? m.getTryoutAt() : null, tryout ? m.getTryoutPlace() : null);
            return new MessageResponse(m.getId(), MessageKind.APPLICATION_EVENT, m.getSenderSide(), m.getSenderSide() == viewer, null, null,
                    m.getCourse() == null ? null : m.getCourse().getId(), m.getCreatedAt(), event);
        }
        String sender;
        if (m.getSenderSide() == ChatSide.PROVIDER) {
            sender = c.getProvider().getName(); // the provider's name, never the manager's
        } else {
            sender = viewer == ChatSide.PROVIDER ? fullName(c.getUserAccount()) : null;
        }
        return new MessageResponse(m.getId(), MessageKind.TEXT, m.getSenderSide(), m.getSenderSide() == viewer, sender, m.getBody(),
                m.getCourse() == null ? null : m.getCourse().getId(), m.getCreatedAt(), null);
    }

    // ---------------------------------------------------------------- thread responses

    private List<ConversationResponse> userResponses(List<ConversationEntity> list, UUID accountId) {
        Map<UUID, Long> unread = unread(list, ChatSide.PROVIDER, accountId);
        Map<UUID, LastMessageResponse> last = lastMessages(list);
        Map<UUID, LastEventResponse> lastEvents = lastEvents(list);
        Map<UUID, com.kursbul.api.dto.image.ImageResponse> logos = imageViews.providerLogos(list.stream().map(c -> c.getProvider().getId()).distinct().toList());
        List<ConversationResponse> out = new ArrayList<>(list.size());
        for (ConversationEntity c : list) {
            out.add(new ConversationResponse(c.getId(), c.getProvider().getId(), c.getProvider().getName(), logos.get(c.getProvider().getId()),
                    c.getCourse() == null ? null : c.getCourse().getId(), c.getCourse() == null ? null : c.getCourse().getName(),
                    c.getStartedBy(), c.getLastMessageAt(), last.get(c.getId()), lastEvents.get(c.getId()), unread.getOrDefault(c.getId(), 0L),
                    c.getUserBlockedAt() != null, canSend(c), c.getCreatedAt()));
        }
        return out;
    }

    private List<ProviderConversationResponse> providerResponses(List<ConversationEntity> list) {
        Map<UUID, Long> unread = unreadForProvider(list);
        Map<UUID, LastMessageResponse> last = lastMessages(list);
        Map<UUID, LastEventResponse> lastEvents = lastEvents(list);
        List<ProviderConversationResponse> out = new ArrayList<>(list.size());
        for (ConversationEntity c : list) {
            out.add(new ProviderConversationResponse(c.getId(), c.getUserAccount().getFirstName(), c.getUserAccount().getLastName(),
                    c.getCourse() == null ? null : c.getCourse().getId(), c.getCourse() == null ? null : c.getCourse().getName(),
                    c.getStartedBy(), c.getLastMessageAt(), last.get(c.getId()), lastEvents.get(c.getId()), unread.getOrDefault(c.getId(), 0L),
                    c.getProviderBlockedAt() != null, canSend(c), c.getCreatedAt()));
        }
        return out;
    }

    private static boolean canSend(ConversationEntity c) {
        return c.getUserBlockedAt() == null && c.getProviderBlockedAt() == null;
    }

    /** The provider side shares one read mark per thread, so the number is the same for every manager. */
    private Map<UUID, Long> unreadForProvider(List<ConversationEntity> list) {
        Map<UUID, Long> out = new HashMap<>();
        if (list.isEmpty()) {
            return out;
        }
        for (Object[] row : messages.unreadCountsForProvider(list.stream().map(ConversationEntity::getId).toList())) {
            out.put((UUID) row[0], ((Number) row[1]).longValue());
        }
        return out;
    }

    private Map<UUID, Long> unread(List<ConversationEntity> list, ChatSide otherSide, UUID accountId) {
        Map<UUID, Long> out = new HashMap<>();
        if (list.isEmpty()) {
            return out;
        }
        for (Object[] row : messages.unreadCounts(list.stream().map(ConversationEntity::getId).toList(), otherSide, accountId)) {
            out.put((UUID) row[0], ((Number) row[1]).longValue());
        }
        return out;
    }

    private Map<UUID, LastMessageResponse> lastMessages(List<ConversationEntity> list) {
        Map<UUID, LastMessageResponse> out = new HashMap<>();
        if (list.isEmpty()) {
            return out;
        }
        for (MessageEntity m : messages.lastOf(list.stream().map(ConversationEntity::getId).toList())) {
            out.put(m.getConversation().getId(), new LastMessageResponse(preview(m.getBody()), m.getSenderSide(), m.getCreatedAt()));
        }
        return out;
    }

    /** Threads whose newest item (of any kind) is a step line: the status and the course name of that line. */
    private Map<UUID, LastEventResponse> lastEvents(List<ConversationEntity> list) {
        Map<UUID, LastEventResponse> out = new HashMap<>();
        if (list.isEmpty()) {
            return out;
        }
        for (MessageEntity m : messages.lastItemOf(list.stream().map(ConversationEntity::getId).toList())) {
            if (m.getKind() == MessageKind.APPLICATION_EVENT) {
                out.put(m.getConversation().getId(), new LastEventResponse(m.getEventStatus(), m.getEventCourseName()));
            }
        }
        return out;
    }

    private static String preview(String body) {
        int chars = body.codePointCount(0, body.length());
        return chars <= PREVIEW_CHARS ? body : body.substring(0, body.offsetByCodePoints(0, PREVIEW_CHARS));
    }

    private static String fullName(AccountEntity a) {
        return (a.getFirstName() + " " + a.getLastName()).trim();
    }

    private static <T> PageResponse<T> page(Page<?> source, List<T> items) {
        return new PageResponse<>(items, source.getNumber(), source.getSize(), source.getTotalElements(), source.getTotalPages());
    }
}
