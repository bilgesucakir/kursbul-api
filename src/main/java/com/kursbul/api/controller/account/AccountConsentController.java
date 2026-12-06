package com.kursbul.api.controller.account;

import com.kursbul.api.dto.account.AcceptLegalRequest;
import com.kursbul.api.service.account.ConsentService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Accepting new versions of the terms and the privacy notice after launch (docs/26-api-legal.md). Self only. */
@Tag(name = "Accounts", description = "The signed-in account: read, verify email, change password, delete")
@RestController
@RequestMapping(path = "/api/v1/accounts/{accountId}", produces = MediaType.APPLICATION_JSON_VALUE)
public class AccountConsentController {

    private final ConsentService consents;

    public AccountConsentController(ConsentService consents) {
        this.consents = consents;
    }

    @Operation(summary = "Accept the current terms of use and privacy notice again (self only; both versions must be the current ones, else 400 LEGAL_VERSION_OUTDATED)")
    @PostMapping(path = "/consents", consumes = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize("@access.isSelf(#accountId)")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void accept(@PathVariable UUID accountId, @Valid @RequestBody AcceptLegalRequest request) {
        consents.accept(accountId, request);
    }
}
