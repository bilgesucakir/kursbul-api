package com.kursbul.api.service.chat;

import com.kursbul.api.dto.chat.ConversationListSort;
import com.kursbul.api.dto.chat.ConversationResponse;
import com.kursbul.api.dto.chat.MessageListResponse;
import com.kursbul.api.dto.chat.MessageResponse;
import com.kursbul.api.dto.chat.ProviderConversationResponse;
import com.kursbul.api.dto.chat.SendMessageRequest;
import com.kursbul.api.dto.chat.StartConversationRequest;
import com.kursbul.api.dto.chat.StartFromApplicationRequest;
import com.kursbul.api.dto.common.PageResponse;
import java.util.UUID;

/**
 * Chat (doc 21): one thread per provider and user account, REST and polling. Both sides share the same core; they differ
 * in how a thread is found and who may start one. The controllers do the gate ({@code @access.isSelf} for the user,
 * {@code @access.isProviderMember} for the provider's managers, admins get 403), and every thread is looked up together
 * with its side (the account of the path or the provider of the path), so another side's thread is a 404.
 * Message text is never logged, never put in the activity log and never put in a notification.
 */
public interface ChatService {

    /** The answer of a start call and whether the thread was new (201) or reused (200). */
    record Started<T>(T conversation, boolean created) {
    }

    /** Starts the thread with a public provider (from its page or a course page), or reuses it, and sends the first message. */
    Started<ConversationResponse> startAsUser(UUID accountId, StartConversationRequest req);

    PageResponse<ConversationResponse> listForUser(UUID accountId, int page, int size);

    ConversationResponse getForUser(UUID accountId, UUID conversationId);

    MessageListResponse messagesForUser(UUID accountId, UUID conversationId, UUID before, UUID after, int size);

    MessageResponse sendAsUser(UUID accountId, UUID conversationId, SendMessageRequest req);

    ConversationResponse markReadAsUser(UUID accountId, UUID conversationId);

    ConversationResponse blockAsUser(UUID accountId, UUID conversationId);

    /** Only clears the user's own block: a block by the provider stays. */
    ConversationResponse unblockAsUser(UUID accountId, UUID conversationId);

    /**
     * Starts the thread with the account behind an application of this provider, or reuses it, and sends the first
     * message. A NEW thread needs an active application (SUBMITTED, IN_REVIEW, TRYOUT_PENDING, ACCEPTED); an existing
     * thread is reused whatever the status of the application is. The client never sends an account id.
     */
    Started<ProviderConversationResponse> startFromApplication(UUID providerId, UUID applicationId, StartFromApplicationRequest req);

    PageResponse<ProviderConversationResponse> listForProvider(UUID providerId, ConversationListSort sort, int page, int size);

    ProviderConversationResponse getForProvider(UUID providerId, UUID conversationId);

    MessageListResponse messagesForProvider(UUID providerId, UUID conversationId, UUID before, UUID after, int size);

    MessageResponse sendAsProvider(UUID providerId, UUID conversationId, SendMessageRequest req);

    ProviderConversationResponse markReadAsProvider(UUID providerId, UUID conversationId);

    ProviderConversationResponse blockAsProvider(UUID providerId, UUID conversationId);

    /** Only clears the provider's own block: a block by the user stays. */
    ProviderConversationResponse unblockAsProvider(UUID providerId, UUID conversationId);
}
