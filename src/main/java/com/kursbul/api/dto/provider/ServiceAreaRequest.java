package com.kursbul.api.dto.provider;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;

/** The complete list of district ids (replaces the old list). An empty list clears it. */
public record ServiceAreaRequest(@NotNull @Size(max = 50) List<@NotNull Integer> districtIds) {
}
