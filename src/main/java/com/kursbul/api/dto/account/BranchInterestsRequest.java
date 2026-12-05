package com.kursbul.api.dto.account;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;

/** The complete set of interested branches (replaces the old one). Duplicates are ignored; an empty list clears. */
public record BranchInterestsRequest(
        @NotNull @Size(max = BranchInterestsRequest.MAX) List<@NotNull Integer> branchIds) {

    public static final int MAX = 20;
}
