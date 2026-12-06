package com.kursbul.api.dto.admin;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import tools.jackson.databind.JsonNode;

/**
 * The body of an admin edit (admin panel A7, doc 23 section 6): a JSON merge of the fields to change into the object as it is.
 *
 * @param note    required, 1 to 500 characters, no personal data: it goes to the activity log and, for provider, location and course
 *                edits, to the provider team's history
 * @param version the version the admin saw (providers, locations, courses: 409 on a stale one, as for the provider's own edit); null for
 *                accounts, which have no version
 * @param changes an object with only the fields to change, named as in the owner's own request (doc 13, 15, 16); a field set to null is
 *                cleared. Unknown names, {@code version} and the account's {@code email} are 400 {@code UNKNOWN_FIELD}
 */
public record AdminEditRequest(@NotBlank @Size(max = 500) String note, Integer version, @NotNull JsonNode changes) {
}
