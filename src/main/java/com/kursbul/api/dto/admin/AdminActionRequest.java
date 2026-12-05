package com.kursbul.api.dto.admin;

import jakarta.validation.constraints.Size;

/**
 * The optional body of every admin action (resolve, dismiss, deactivate, suspend, unpublish, remove ...): a short internal note.
 * Free text typed by the admin: it must not hold personal data. It is stored (report) or logged (other actions) and never
 * shown to the reporter or to the person concerned, except where the action is scoped to a provider (doc 23).
 */
public record AdminActionRequest(@Size(max = 500) String note) {
}
