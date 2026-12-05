package com.kursbul.api.controller.account;

import com.kursbul.api.dto.account.IdentityResponse;
import com.kursbul.api.dto.account.LinkAppleRequest;
import com.kursbul.api.dto.account.LinkGoogleRequest;
import com.kursbul.api.service.account.IdentityService;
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

/** The sign-in methods of an account (self only, verified email required). */
@Tag(name = "Identities", description = "Linked sign-in methods of an account (Google, Apple)")
@RestController
@RequestMapping(path = "/api/v1/accounts/{accountId}/identities", produces = MediaType.APPLICATION_JSON_VALUE)
public class IdentityController {

    private final IdentityService identityService;

    public IdentityController(IdentityService identityService) {
        this.identityService = identityService;
    }

    @Operation(summary = "List linked sign-in methods")
    @GetMapping
    @PreAuthorize("@access.isSelf(#accountId)")
    public List<IdentityResponse> list(@PathVariable UUID accountId) {
        return identityService.list(accountId);
    }

    @Operation(summary = "Link a Google account")
    @PostMapping(path = "/google", consumes = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize("@access.isSelf(#accountId)")
    @ResponseStatus(HttpStatus.CREATED)
    public IdentityResponse linkGoogle(@PathVariable UUID accountId, @Valid @RequestBody LinkGoogleRequest request, HttpServletRequest http) {
        return identityService.linkGoogle(accountId, request, ClientIp.of(http));
    }

    @Operation(summary = "Link an Apple account")
    @PostMapping(path = "/apple", consumes = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize("@access.isSelf(#accountId)")
    @ResponseStatus(HttpStatus.CREATED)
    public IdentityResponse linkApple(@PathVariable UUID accountId, @Valid @RequestBody LinkAppleRequest request, HttpServletRequest http) {
        return identityService.linkApple(accountId, request, ClientIp.of(http));
    }

    @Operation(summary = "Unlink a sign-in method")
    @DeleteMapping("/{identityId}")
    @PreAuthorize("@access.isSelf(#accountId)")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void unlink(@PathVariable UUID accountId, @PathVariable UUID identityId) {
        identityService.unlink(accountId, identityId);
    }
}
