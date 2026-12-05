package com.kursbul.api.controller.provider;

import com.kursbul.api.dto.provider.AcceptInvitationRequest;
import com.kursbul.api.dto.provider.InvitationRequest;
import com.kursbul.api.dto.provider.InvitationResponse;
import com.kursbul.api.dto.provider.ProviderResponse;
import com.kursbul.api.service.provider.ProviderInvitationService;
import com.kursbul.api.util.ClientIp;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Manager invitations (doc 15). */
@Tag(name = "Provider invitations", description = "Invite managers by email and accept an invitation")
@RestController
@RequestMapping(path = "/api/v1", produces = MediaType.APPLICATION_JSON_VALUE)
public class ProviderInvitationController {

    private final ProviderInvitationService invitations;

    public ProviderInvitationController(ProviderInvitationService invitations) {
        this.invitations = invitations;
    }

    @Operation(summary = "Invite a manager by email (owner); the token is sent by email only")
    @PostMapping(path = "/providers/{providerId}/invitations", consumes = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize("@access.isProviderMember(#providerId) or @access.isAdmin()")
    @ResponseStatus(HttpStatus.CREATED)
    public InvitationResponse invite(@PathVariable UUID providerId, @Valid @RequestBody InvitationRequest request) {
        return invitations.invite(providerId, request);
    }

    @Operation(summary = "List the open invitations (owner)")
    @GetMapping("/providers/{providerId}/invitations")
    @PreAuthorize("@access.isProviderMember(#providerId) or @access.isAdmin()")
    public List<InvitationResponse> list(@PathVariable UUID providerId) {
        return invitations.list(providerId);
    }

    @Operation(summary = "Revoke an open invitation (owner)")
    @DeleteMapping("/providers/{providerId}/invitations/{invitationId}")
    @PreAuthorize("@access.isProviderMember(#providerId) or @access.isAdmin()")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void revoke(@PathVariable UUID providerId, @PathVariable UUID invitationId) {
        invitations.revoke(providerId, invitationId);
    }

    @Operation(summary = "Accept an invitation with the token from the email (the invited provider-manager account)")
    @PostMapping(path = "/provider-invitations/accept", consumes = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize("hasRole('PROVIDER_MANAGER')")
    public ProviderResponse accept(@Valid @RequestBody AcceptInvitationRequest request, HttpServletRequest http) {
        return invitations.accept(request.token(), ClientIp.of(http));
    }
}
