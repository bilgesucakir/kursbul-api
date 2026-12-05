package com.kursbul.api.dto.admin;

import java.util.UUID;

/** An account as the admin sees it in a list or a context: the id and the display name, nothing else. */
public record AdminPerson(UUID accountId, String name) {
}
