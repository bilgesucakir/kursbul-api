package com.kursbul.api.controller.chat;

import com.kursbul.api.dto.chat.ConversationListSort;
import com.kursbul.api.dto.chat.MessageListResponse;
import com.kursbul.api.dto.chat.MessageResponse;
import com.kursbul.api.dto.chat.ProviderConversationResponse;
import com.kursbul.api.dto.chat.SendMessageRequest;
import com.kursbul.api.dto.chat.StartFromApplicationRequest;
import com.kursbul.api.dto.common.PageResponse;
import com.kursbul.api.service.chat.ChatService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Chat, the provider's side (doc 21). OWNER and STAFF of the provider only (an admin gets 403 as well). A thread of
 * another provider, or an application of another provider, answers 404 under your own provider id.
 */
@Tag(name = "Chat (provider)", description = "Reply to users and message applicants as the provider")
@RestController
@RequestMapping(path = "/api/v1/providers/{providerId}", produces = MediaType.APPLICATION_JSON_VALUE)
public class ProviderChatController {

    private static final String MEMBER = "@access.isProviderMember(#providerId)";

    private final ChatService chat;

    public ProviderChatController(ChatService chat) {
        this.chat = chat;
    }

    @Operation(summary = "Message the account behind an application (SUBMITTED, IN_REVIEW, TRYOUT_PENDING or ACCEPTED): starts the thread or reuses it, and sends the first message. 201 new thread, 200 reused")
    @PostMapping(path = "/applications/{applicationId}/conversation", consumes = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize(MEMBER)
    public ResponseEntity<ProviderConversationResponse> start(@PathVariable UUID providerId, @PathVariable UUID applicationId,
                                                              @Valid @RequestBody StartFromApplicationRequest request) {
        ChatService.Started<ProviderConversationResponse> s = chat.startFromApplication(providerId, applicationId, request);
        return ResponseEntity.status(s.created() ? HttpStatus.CREATED : HttpStatus.OK).body(s.conversation());
    }

    @Operation(summary = "The provider's threads with the user's name, a preview and the unread count (one shared read mark for the whole provider); sort NEWEST (default, newest activity first) / OLDEST / NAME_ASC / NAME_DESC, else 400")
    @GetMapping("/conversations")
    @PreAuthorize(MEMBER)
    public PageResponse<ProviderConversationResponse> list(@PathVariable UUID providerId,
                                                           @RequestParam(required = false) ConversationListSort sort,
                                                           @RequestParam(defaultValue = "0") @Min(0) int page,
                                                           @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return chat.listForProvider(providerId, sort, page, size);
    }

    @Operation(summary = "One thread")
    @GetMapping("/conversations/{conversationId}")
    @PreAuthorize(MEMBER)
    public ProviderConversationResponse get(@PathVariable UUID providerId, @PathVariable UUID conversationId) {
        return chat.getForProvider(providerId, conversationId);
    }

    @Operation(summary = "Messages, oldest first. No cursor: the newest page. before = a message id: the page before it. after = a message id: what came after it (polling). Never both")
    @GetMapping("/conversations/{conversationId}/messages")
    @PreAuthorize(MEMBER)
    public MessageListResponse messages(@PathVariable UUID providerId, @PathVariable UUID conversationId,
                                        @RequestParam(required = false) UUID before, @RequestParam(required = false) UUID after,
                                        @RequestParam(defaultValue = "30") @Min(1) @Max(100) int size) {
        return chat.messagesForProvider(providerId, conversationId, before, after, size);
    }

    @Operation(summary = "Reply as the provider (the user sees the provider's name, never the manager's). 409 CONVERSATION_BLOCKED while either side has blocked")
    @PostMapping(path = "/conversations/{conversationId}/messages", consumes = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize(MEMBER)
    @ResponseStatus(HttpStatus.CREATED)
    public MessageResponse send(@PathVariable UUID providerId, @PathVariable UUID conversationId, @Valid @RequestBody SendMessageRequest request) {
        return chat.sendAsProvider(providerId, conversationId, request);
    }

    @Operation(summary = "Mark the thread as read for the whole provider (one shared read mark: every manager sees it read, nobody is recorded as who read it)")
    @PostMapping("/conversations/{conversationId}/read")
    @PreAuthorize(MEMBER)
    public ProviderConversationResponse markRead(@PathVariable UUID providerId, @PathVariable UUID conversationId) {
        return chat.markReadAsProvider(providerId, conversationId);
    }

    @Operation(summary = "Block the user in this thread (for the whole provider): nobody can send until the blocking side unblocks")
    @PostMapping("/conversations/{conversationId}/block")
    @PreAuthorize(MEMBER)
    public ProviderConversationResponse block(@PathVariable UUID providerId, @PathVariable UUID conversationId) {
        return chat.blockAsProvider(providerId, conversationId);
    }

    @Operation(summary = "Remove the provider's own block (a block by the user stays)")
    @PostMapping("/conversations/{conversationId}/unblock")
    @PreAuthorize(MEMBER)
    public ProviderConversationResponse unblock(@PathVariable UUID providerId, @PathVariable UUID conversationId) {
        return chat.unblockAsProvider(providerId, conversationId);
    }
}
