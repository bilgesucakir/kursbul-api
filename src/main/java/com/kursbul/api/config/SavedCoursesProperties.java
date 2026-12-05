package com.kursbul.api.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Settings of the saved courses ({@code kursbul.saved-courses.*}, docs/17-api-users.md).
 *
 * @param max how many courses one account can have saved at the same time (default 500); the next one is 409 SAVED_COURSES_LIMIT
 */
@ConfigurationProperties("kursbul.saved-courses")
public record SavedCoursesProperties(@DefaultValue("500") int max) {
}
