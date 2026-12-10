package com.kursbul.api.service.chat.impl;

import com.kursbul.api.entity.application.ApplicationEntity;
import com.kursbul.api.entity.application.enums.ApplicationStatus;
import com.kursbul.api.entity.chat.ConversationEntity;
import com.kursbul.api.entity.chat.MessageEntity;
import com.kursbul.api.entity.chat.enums.ChatSide;
import com.kursbul.api.entity.chat.enums.MessageKind;
import com.kursbul.api.entity.course.CourseEntity;
import com.kursbul.api.repository.account.AccountRepository;
import com.kursbul.api.repository.chat.ConversationRepository;
import com.kursbul.api.repository.chat.MessageRepository;
import com.kursbul.api.repository.provider.ProviderRepository;
import com.kursbul.api.service.chat.ChatEventService;
import jakarta.persistence.EntityManager;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Writes the step lines (doc 21). It joins the transaction of the status change ({@code MANDATORY}: a line without its change, or a
 * change without its line, must not happen). No text, no name, no form value is read here: only the status, the ids, the course name
 * and, for a tryout invitation, the time and place (never the tryout notes).
 */
@Service
public class ChatEventServiceImpl implements ChatEventService {

    private final ConversationRepository conversations;
    private final MessageRepository messages;
    private final ProviderRepository providers;
    private final AccountRepository accounts;
    private final EntityManager em;

    public ChatEventServiceImpl(ConversationRepository conversations, MessageRepository messages, ProviderRepository providers,
                                AccountRepository accounts, EntityManager em) {
        this.conversations = conversations;
        this.messages = messages;
        this.providers = providers;
        this.accounts = accounts;
        this.em = em;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void recordStep(ApplicationEntity a, UUID providerId) {
        UUID userId = a.getAccount().getId();
        ConversationEntity c = findOrCreate(providerId, userId);
        CourseEntity course = a.getCourse();
        if (course != null) {
            c.setCourse(course);
        }
        ApplicationStatus status = a.getStatus();

        MessageEntity m = new MessageEntity();
        m.setConversation(c);
        m.setKind(MessageKind.APPLICATION_EVENT);
        m.setSenderSide(sideOf(status));
        m.setApplicationId(a.getId());
        m.setEventStatus(status);
        m.setCourse(course);
        m.setEventCourseName(course != null ? course.getName() : a.getCourseNameSnapshot());
        if (status == ApplicationStatus.TRYOUT_PENDING) {
            m.setTryoutAt(a.getTryoutAt());
            m.setTryoutPlace(a.getTryoutPlace());
        }
        messages.saveAndFlush(m);
        // The thread moves up. No read mark moves, no notice is written: the line is quiet.
        c.setLastMessageAt(m.getCreatedAt().truncatedTo(ChronoUnit.MICROS));
        conversations.saveAndFlush(c);
    }

    /** The side that caused the step (doc 21): the user submits, withdraws and leaves; the provider does everything else. */
    static ChatSide sideOf(ApplicationStatus status) {
        return switch (status) {
            case SUBMITTED, WITHDRAWN, LEFT -> ChatSide.USER;
            default -> ChatSide.PROVIDER;
        };
    }

    /**
     * Finds the thread, or creates it (startedBy USER, no limit, no text). A transaction lock on the pair makes two applications of
     * the same account to the same provider at the same time take turns, so the unique key never fails here.
     */
    private ConversationEntity findOrCreate(UUID providerId, UUID userId) {
        em.createNativeQuery("select count(*) from (select pg_advisory_xact_lock(hashtextextended(:k, 0))) l")
                .setParameter("k", "chat-thread:" + providerId + ":" + userId).getSingleResult();
        return conversations.findByProvider_IdAndUserAccount_Id(providerId, userId).orElseGet(() -> {
            ConversationEntity c = new ConversationEntity();
            c.setProvider(providers.getReferenceById(providerId));
            c.setUserAccount(accounts.getReferenceById(userId));
            c.setStartedBy(ChatSide.USER);
            conversations.saveAndFlush(c);
            return c;
        });
    }
}
