package com.kursbul.api.service.chat;

import com.kursbul.api.entity.application.ApplicationEntity;
import java.util.UUID;

/**
 * Application steps as quiet lines inside the thread of the applicant's account with the provider (doc 21, "Application steps in the
 * thread"). Called by the application services in the transaction of the status change. A line is not a message: it never counts as
 * unread, writes no NEW_MESSAGE notice or email, and is not sent by anybody, but it moves the thread up and the thread is created
 * when it is missing (started by the USER, not counted in the daily start limit, no text needed).
 */
public interface ChatEventService {

    /**
     * Adds the line for the CURRENT status of the application (SUBMITTED on a new application, then every later status, and again
     * TRYOUT_PENDING when the invitation is changed). Finds or creates the thread of (provider, the application's account) and points
     * it at the application's course. The side of the line follows from the status: SUBMITTED, WITHDRAWN and LEFT come from the user,
     * every other status from the provider.
     *
     * @param providerId the provider of the course (a deleted course no longer says it)
     */
    void recordStep(ApplicationEntity application, UUID providerId);
}
