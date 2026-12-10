package com.kursbul.api.dto.chat;

import com.kursbul.api.entity.application.enums.ApplicationStatus;

/** Set on a thread in a list when its newest item is an application step line (doc 21). */
public record LastEventResponse(ApplicationStatus status, String courseName) {
}
