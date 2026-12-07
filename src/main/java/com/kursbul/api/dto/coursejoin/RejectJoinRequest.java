package com.kursbul.api.dto.coursejoin;

import jakarta.validation.constraints.Size;

/** Reject a join. The reason is optional and shown to the user. The body may be left out. */
public record RejectJoinRequest(@Size(max = 500) String reason) {
}
