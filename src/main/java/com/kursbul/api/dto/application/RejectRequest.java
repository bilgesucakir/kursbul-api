package com.kursbul.api.dto.application;

import com.kursbul.api.entity.application.enums.RejectionReason;
import jakarta.validation.constraints.Size;

/** Reject: the reason and the note are both optional (doc 05). */
public record RejectRequest(Integer version, RejectionReason reason, @Size(max = 500) String note) {
}
