package com.kursbul.api.controller.provider;

import com.kursbul.api.dto.provider.ChangeRoleRequest;
import com.kursbul.api.dto.provider.MemberResponse;
import com.kursbul.api.service.provider.ProviderMemberService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Managers of a provider (doc 15). Owners manage them; any member may leave. */
@Tag(name = "Provider managers", description = "List, change the role of, remove or leave as a manager")
@RestController
@RequestMapping(path = "/api/v1/providers/{providerId}/members", produces = MediaType.APPLICATION_JSON_VALUE)
public class ProviderMemberController {

    private final ProviderMemberService members;

    public ProviderMemberController(ProviderMemberService members) {
        this.members = members;
    }

    @Operation(summary = "List the managers (owner)")
    @GetMapping
    @PreAuthorize("@access.isProviderMember(#providerId) or @access.isAdmin()")
    public List<MemberResponse> list(@PathVariable UUID providerId) {
        return members.list(providerId);
    }

    @Operation(summary = "Change a manager's role (owner); the last owner cannot be demoted")
    @PutMapping(path = "/{accountId}", consumes = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize("@access.isProviderMember(#providerId) or @access.isAdmin()")
    public MemberResponse changeRole(@PathVariable UUID providerId, @PathVariable UUID accountId,
                                     @Valid @RequestBody ChangeRoleRequest request) {
        return members.changeRole(providerId, accountId, request.role());
    }

    @Operation(summary = "Remove a manager (owner), or leave the provider (the manager themself)")
    @DeleteMapping("/{accountId}")
    @PreAuthorize("@access.isProviderMember(#providerId) or @access.isAdmin()")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void remove(@PathVariable UUID providerId, @PathVariable UUID accountId) {
        members.remove(providerId, accountId);
    }
}
