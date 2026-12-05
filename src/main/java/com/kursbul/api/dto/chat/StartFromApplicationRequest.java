package com.kursbul.api.dto.chat;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** A provider starts (or continues) the thread with the account behind one of its applications. The first message. */
public record StartFromApplicationRequest(@NotBlank @Size(max = 2000) String body) {
}
