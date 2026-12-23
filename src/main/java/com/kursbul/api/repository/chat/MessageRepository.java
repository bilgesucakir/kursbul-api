package com.kursbul.api.repository.chat;

import com.kursbul.api.entity.chat.MessageEntity;
import com.kursbul.api.entity.chat.enums.ChatSide;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * Spring Data repository for {@link MessageEntity}. Messages are always read through a conversation the caller was
 * already allowed to open. Order is (created_at, id), the same everywhere, so the cursors of the chat API are stable.
 */
public interface MessageRepository extends JpaRepository<MessageEntity, UUID> {

    Optional<MessageEntity> findByIdAndConversation_Id(UUID id, UUID conversationId);

    /** Newest first. */
    @Query("select m from MessageEntity m where m.conversation.id = :cid order by m.createdAt desc, m.id desc")
    List<MessageEntity> latest(@Param("cid") UUID conversationId, Pageable page);

    /** Strictly older than the cursor, newest first. */
    @Query("select m from MessageEntity m where m.conversation.id = :cid and (m.createdAt < :at or (m.createdAt = :at and m.id < :id)) "
            + "order by m.createdAt desc, m.id desc")
    List<MessageEntity> olderThan(@Param("cid") UUID conversationId, @Param("at") Instant at, @Param("id") UUID id, Pageable page);

    /** Strictly newer than the cursor, oldest first. */
    @Query("select m from MessageEntity m where m.conversation.id = :cid and (m.createdAt > :at or (m.createdAt = :at and m.id > :id)) "
            + "order by m.createdAt asc, m.id asc")
    List<MessageEntity> newerThan(@Param("cid") UUID conversationId, @Param("at") Instant at, @Param("id") UUID id, Pageable page);

    /** The newest TEXT message of each listed conversation (step lines are not messages). */
    @Query("select m from MessageEntity m where m.conversation.id in :ids and m.kind = com.kursbul.api.entity.chat.enums.MessageKind.TEXT and not exists (select 1 from MessageEntity n where n.conversation.id = m.conversation.id and n.kind = com.kursbul.api.entity.chat.enums.MessageKind.TEXT "
            + "and (n.createdAt > m.createdAt or (n.createdAt = m.createdAt and n.id > m.id)))")
    List<MessageEntity> lastOf(@Param("ids") Collection<UUID> conversationIds);

    /** The newest item of each listed conversation, of any kind: tells whether the thread ends with a step line ({@code lastEvent}). */
    @Query("select m from MessageEntity m where m.conversation.id in :ids and not exists (select 1 from MessageEntity n where n.conversation.id = m.conversation.id "
            + "and (n.createdAt > m.createdAt or (n.createdAt = m.createdAt and n.id > m.id)))")
    List<MessageEntity> lastItemOf(@Param("ids") Collection<UUID> conversationIds);

    /**
     * The step lines of one application, newest first (doc 19 `history`): each row is {status, createdAt}. Read by application id, not
     * through a conversation: the caller already owns the application. Only the status and the time, never the tryout place.
     */
    @Query("select m.eventStatus, m.createdAt from MessageEntity m where m.applicationId = :aid and m.kind = com.kursbul.api.entity.chat.enums.MessageKind.APPLICATION_EVENT "
            + "order by m.createdAt desc, m.id desc")
    List<Object[]> stepsOf(@Param("aid") UUID applicationId);

    /** Unread = messages of the OTHER side that the account has not read (no read state at or after their time). Rows: [conversationId, count]. */
    @Query("select m.conversation.id, count(m) from MessageEntity m where m.conversation.id in :ids and m.kind = com.kursbul.api.entity.chat.enums.MessageKind.TEXT and m.senderSide = :otherSide "
            + "and not exists (select 1 from ConversationReadStateEntity r where r.conversation.id = m.conversation.id "
            + "and r.account.id = :accountId and r.lastReadAt >= m.createdAt) group by m.conversation.id")
    List<Object[]> unreadCounts(@Param("ids") Collection<UUID> conversationIds, @Param("otherSide") ChatSide otherSide, @Param("accountId") UUID accountId);

    /**
     * The provider side: unread = messages of the USER side after the one shared read mark of the thread ({@code conversation.provider_read_at},
     * doc 21), the same number for every manager. Rows: [conversationId, count].
     */
    @Query("select m.conversation.id, count(m) from MessageEntity m where m.conversation.id in :ids and m.kind = com.kursbul.api.entity.chat.enums.MessageKind.TEXT and m.senderSide = com.kursbul.api.entity.chat.enums.ChatSide.USER "
            + "and (m.conversation.providerReadAt is null or m.conversation.providerReadAt < m.createdAt) group by m.conversation.id")
    List<Object[]> unreadCountsForProvider(@Param("ids") Collection<UUID> conversationIds);

    /** Who may read a message: its conversation's user, or a member of its conversation's provider. Used to check message reports. */
    @Query("select count(m) > 0 from MessageEntity m where m.id = :messageId and m.kind = com.kursbul.api.entity.chat.enums.MessageKind.TEXT and (m.conversation.userAccount.id = :accountId "
            + "or exists (select 1 from ProviderMemberEntity pm where pm.id.providerId = m.conversation.provider.id and pm.id.accountId = :accountId))")
    boolean isReadableBy(@Param("messageId") UUID messageId, @Param("accountId") UUID accountId);
}
