package com.kursbul.api.controller.provider;

import com.kursbul.api.dto.auth.MessageResponse;
import com.kursbul.api.dto.provider.DeleteProviderRequest;
import com.kursbul.api.dto.provider.ProviderRequest;
import com.kursbul.api.dto.provider.ProviderResponse;
import com.kursbul.api.service.provider.ProviderDeletionService;
import com.kursbul.api.service.provider.ProviderService;
import com.kursbul.api.util.ClientIp;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Provider pages (doc 15). Reading needs a manager of that provider (or an admin); changing needs any manager (only deleting the provider and the team are owner-only);
 * switching the monthly summary email is owner-only (403 OWNER_ONLY). No "/me": the ids are in the path.
 */
@Tag(name = "Providers", description = "Provider page: create, read, update, delete")
@RestController
@RequestMapping(path = "/api/v1", produces = MediaType.APPLICATION_JSON_VALUE)
public class ProviderController {

    private final ProviderService providers;
    private final ProviderDeletionService deletion;

    public ProviderController(ProviderService providers, ProviderDeletionService deletion) {
        this.providers = providers;
        this.deletion = deletion;
    }

    @Operation(summary = "Create a provider (provider-manager accounts only; the caller becomes its owner)")
    @PostMapping(path = "/providers", consumes = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize("hasRole('PROVIDER_MANAGER')")
    @ResponseStatus(HttpStatus.CREATED)
    public ProviderResponse create(@Valid @RequestBody ProviderRequest request) {
        return providers.create(request);
    }

    @Operation(summary = "Get a provider (managers of it, or an admin)")
    @GetMapping("/providers/{providerId}")
    @PreAuthorize("@access.isProviderMember(#providerId) or @access.isAdmin()")
    public ProviderResponse get(@PathVariable UUID providerId) {
        return providers.get(providerId);
    }

    @Operation(summary = "Update a provider: full replace incl. disability info and key people (owner)")
    @PutMapping(path = "/providers/{providerId}", consumes = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize("@access.isProviderMember(#providerId) or @access.isAdmin()")
    public ProviderResponse update(@PathVariable UUID providerId, @Valid @RequestBody ProviderRequest request) {
        return providers.update(providerId, request);
    }

    @Operation(summary = "Send the code that confirms deleting the provider (owners without a password)")
    @PostMapping("/providers/{providerId}/deletion-code")
    @PreAuthorize("@access.isProviderMember(#providerId) or @access.isAdmin()")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public MessageResponse sendDeletionCode(@PathVariable UUID providerId, HttpServletRequest http) {
        deletion.sendCode(providerId, ClientIp.of(http));
        return new MessageResponse("A confirmation code has been sent.");
    }

    @Operation(summary = "Delete the provider with everything under it (owner, re-authentication with password or code)")
    @DeleteMapping(path = "/providers/{providerId}", consumes = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize("@access.isProviderMember(#providerId) or @access.isAdmin()")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable UUID providerId, @Valid @RequestBody(required = false) DeleteProviderRequest request,
                       HttpServletRequest http) {
        deletion.delete(providerId, request, ClientIp.of(http));
    }

    @Operation(summary = "The provider an account manages (self or admin); 404 NO_PROVIDER when none")
    @GetMapping("/accounts/{accountId}/provider")
    @PreAuthorize("@access.isSelfOrAdmin(#accountId)")
    public ProviderResponse ofAccount(@PathVariable UUID accountId) {
        return providers.getForAccount(accountId);
    }
}
