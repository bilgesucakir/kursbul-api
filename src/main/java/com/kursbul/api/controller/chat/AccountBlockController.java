package com.kursbul.api.controller.chat;

import com.kursbul.api.dto.chat.BlockedProviderResponse;
import com.kursbul.api.service.chat.BlockedProviderService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import java.util.UUID;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** The providers I blocked in chat (doc 21). Self only (an admin gets 403 as well). Unblocking reuses the conversation route. */
@Tag(name = "Chat (user)", description = "Blocked providers")
@RestController
@RequestMapping(path = "/api/v1/accounts/{accountId}/blocks", produces = MediaType.APPLICATION_JSON_VALUE)
public class AccountBlockController {

    private final BlockedProviderService blocks;

    public AccountBlockController(BlockedProviderService blocks) {
        this.blocks = blocks;
    }

    @Operation(summary = "Providers I blocked in chat, newest first (providerId, providerName, conversationId, blockedAt). Unblock with POST /conversations/{conversationId}/unblock")
    @GetMapping
    @PreAuthorize("@access.isSelf(#accountId)")
    public List<BlockedProviderResponse> list(@PathVariable UUID accountId) {
        return blocks.list(accountId);
    }
}
