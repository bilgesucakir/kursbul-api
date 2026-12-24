package com.kursbul.api.dto.notification;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import java.util.List;

/**
 * The switches to change (at most every type on every channel: 8 types x 2 channels). Switches that are not listed stay as they are; the same type and
 * channel twice is an error.
 */
public record PreferencesRequest(@NotEmpty @Size(max = 16) List<@Valid PreferenceItem> preferences) {
}
