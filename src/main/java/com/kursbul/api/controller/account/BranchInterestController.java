package com.kursbul.api.controller.account;

import com.kursbul.api.dto.account.BranchInterestResponse;
import com.kursbul.api.dto.account.BranchInterestsRequest;
import com.kursbul.api.service.account.BranchInterestService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Branch interests of a user account (doc 17). Read: self or admin. Write: self only. */
@Tag(name = "Branch interests", description = "The branches a user is interested in (used for notifications)")
@RestController
@RequestMapping(path = "/api/v1/accounts/{accountId}/branch-interests", produces = MediaType.APPLICATION_JSON_VALUE)
public class BranchInterestController {

    private final BranchInterestService interests;

    public BranchInterestController(BranchInterestService interests) {
        this.interests = interests;
    }

    @Operation(summary = "List the interested branches (self or admin)")
    @GetMapping
    @PreAuthorize("@access.isSelfOrAdmin(#accountId)")
    public List<BranchInterestResponse> list(@PathVariable UUID accountId) {
        return interests.list(accountId);
    }

    @Operation(summary = "Replace the interested branches (self only, at most 20, empty list clears)")
    @PutMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize("@access.isSelf(#accountId)")
    public List<BranchInterestResponse> replace(@PathVariable UUID accountId, @Valid @RequestBody BranchInterestsRequest request) {
        return interests.replace(accountId, request);
    }
}
