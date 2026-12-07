package com.kursbul.api.dto.chat;

/**
 * The fixed sort whitelist of the provider's conversation list (doc 21). {@code sort} left out is {@link #NEWEST}. Any other
 * value is 400 {@code INVALID_REQUEST}.
 */
public enum ConversationListSort {
    /** Latest message first (threads without a message last). */
    NEWEST,
    /** Oldest last message first (threads without a message last). */
    OLDEST,
    /** The user's first name, then last name, A to Z, Turkish letters folded ({@code fold_tr}). */
    NAME_ASC,
    /** The same, Z to A. */
    NAME_DESC
}
