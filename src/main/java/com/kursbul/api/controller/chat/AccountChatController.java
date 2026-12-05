package com.kursbul.api.controller.chat;

import com.kursbul.api.dto.chat.ConversationResponse;
import com.kursbul.api.dto.chat.MessageListResponse;
import com.kursbul.api.dto.chat.MessageResponse;
import com.kursbul.api.dto.chat.SendMessageRequest;
import com.kursbul.api.dto.chat.StartConversationRequest;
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
 * Chat, the user's side (doc 21). Self only (an admin gets 403 as well). A thread of another account answers 404
 * CONVERSATION_NOT_FOUND, exactly like one that does not exist.
 */
@Tag(name = "Chat (user)", description = "Message providers: threads, messages (polling), read marks, block")
@RestController
@RequestMapping(path = "/api/v1/accounts/{accountId}/conversations", produces = MediaType.APPLICATION_JSON_VALUE)
public class AccountChatController {

    private static final String SELF = "@access.isSelf(#accountId)";

    private final ChatService chat;

    public AccountChatController(ChatService chat) {
        this.chat = chat;
    }

    @Operation(summary = "Message a provider (from its page or a course page): starts the thread or reuses it, and sends the first message. 201 new thread, 200 reused")
    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize(SELF)
    public ResponseEntity<ConversationResponse> start(@PathVariable UUID accountId, @Valid @RequestBody StartConversationRequest request) {
        ChatService.Started<ConversationResponse> s = chat.startAsUser(accountId, request);
        return ResponseEntity.status(s.created() ? HttpStatus.CREATED : HttpStatus.OK).body(s.conversation());
    }

    @Operation(summary = "My threads, newest activity first, with the provider name, a preview of the last message and the unread count")
    @GetMapping
    @PreAuthorize(SELF)
    public PageResponse<ConversationResponse> list(@PathVariable UUID accountId,
                                                   @RequestParam(defaultValue = "0") @Min(0) int page,
                                                   @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return chat.listForUser(accountId, page, size);
    }

    @Operation(summary = "One thread")
    @GetMapping("/{conversationId}")
    @PreAuthorize(SELF)
    public ConversationResponse get(@PathVariable UUID accountId, @PathVariable UUID conversationId) {
        return chat.getForUser(accountId, conversationId);
    }

    @Operation(summary = "Messages, oldest first. No cursor: the newest page. before = a message id: the page before it. after = a message id: what came after it (polling). Never both")
    @GetMapping("/{conversationId}/messages")
    @PreAuthorize(SELF)
    public MessageListResponse messages(@PathVariable UUID accountId, @PathVariable UUID conversationId,
                                        @RequestParam(required = false) UUID before, @RequestParam(required = false) UUID after,
                                        @RequestParam(defaultValue = "30") @Min(1) @Max(100) int size) {
        return chat.messagesForUser(accountId, conversationId, before, after, size);
    }

    @Operation(summary = "Send a message (1 to 2000 characters). 409 CONVERSATION_BLOCKED while either side has blocked; 429 over the sending limits")
    @PostMapping(path = "/{conversationId}/messages", consumes = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize(SELF)
    @ResponseStatus(HttpStatus.CREATED)
    public MessageResponse send(@PathVariable UUID accountId, @PathVariable UUID conversationId, @Valid @RequestBody SendMessageRequest request) {
        return chat.sendAsUser(accountId, conversationId, request);
    }

    @Operation(summary = "Mark the thread as read (unread count 0; its unread notices are read too)")
    @PostMapping("/{conversationId}/read")
    @PreAuthorize(SELF)
    public ConversationResponse markRead(@PathVariable UUID accountId, @PathVariable UUID conversationId) {
        return chat.markReadAsUser(accountId, conversationId);
    }

    @Operation(summary = "Block the provider in this thread: nobody can send until the blocking side unblocks. Reading stays possible")
    @PostMapping("/{conversationId}/block")
    @PreAuthorize(SELF)
    public ConversationResponse block(@PathVariable UUID accountId, @PathVariable UUID conversationId) {
        return chat.blockAsUser(accountId, conversationId);
    }

    @Operation(summary = "Remove my own block (a block by the provider stays)")
    @PostMapping("/{conversationId}/unblock")
    @PreAuthorize(SELF)
    public ConversationResponse unblock(@PathVariable UUID accountId, @PathVariable UUID conversationId) {
        return chat.unblockAsUser(accountId, conversationId);
    }
}
