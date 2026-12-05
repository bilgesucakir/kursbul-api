package com.kursbul.api.dto.notification;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import java.util.List;

/** The switches to change. Switches that are not listed stay as they are; the same type and channel twice is an error. */
public record PreferencesRequest(@NotEmpty @Size(max = 14) List<@Valid PreferenceItem> preferences) {
}
