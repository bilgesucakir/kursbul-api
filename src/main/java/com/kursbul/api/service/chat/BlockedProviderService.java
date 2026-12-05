package com.kursbul.api.service.chat;

import com.kursbul.api.dto.chat.BlockedProviderResponse;
import java.util.List;
import java.util.UUID;

/** The providers an account blocked in chat (doc 21, "Block"). Reading only: block and unblock stay on the conversation routes. */
public interface BlockedProviderService {

    /** Newest block first. Only the user's own block counts: a provider blocking the user is not listed (who blocked is not said). */
    List<BlockedProviderResponse> list(UUID accountId);
}
