package com.kursbul.api.service.chat.impl;

import com.kursbul.api.dto.chat.BlockedProviderResponse;
import com.kursbul.api.repository.chat.ConversationRepository;
import com.kursbul.api.service.chat.BlockedProviderService;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** The providers an account blocked in chat (doc 21, "Block"). Reading only: block and unblock stay on the conversation routes. */
@Service
public class BlockedProviderServiceImpl implements BlockedProviderService {

    private final ConversationRepository conversations;

    public BlockedProviderServiceImpl(ConversationRepository conversations) {
        this.conversations = conversations;
    }

    /** Newest block first. Only the user's own block counts: a provider blocking the user is not listed (who blocked is not said). */
    @Override
    @Transactional(readOnly = true)
    public List<BlockedProviderResponse> list(UUID accountId) {
        return conversations.findBlockedByUser(accountId).stream()
                .map(c -> new BlockedProviderResponse(c.getProvider().getId(), c.getProvider().getName(), c.getId(), c.getUserBlockedAt()))
                .toList();
    }
}
