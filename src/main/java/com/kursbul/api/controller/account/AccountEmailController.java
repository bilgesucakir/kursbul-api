package com.kursbul.api.controller.account;

import com.kursbul.api.dto.account.EmailChangeRequest;
import com.kursbul.api.dto.account.VerifyCodeRequest;
import com.kursbul.api.dto.auth.MessageResponse;
import com.kursbul.api.service.account.EmailChangeService;
import com.kursbul.api.util.ClientIp;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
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

/** Change the account's email address (doc 13). Self only (an admin gets 403 as well); needs a verified email like every other account route. */
@Tag(name = "Accounts", description = "Change the email address")
@RestController
@RequestMapping(path = "/api/v1/accounts/{accountId}/email-change", produces = MediaType.APPLICATION_JSON_VALUE)
public class AccountEmailController {

    private static final String SELF = "@access.isSelf(#accountId)";

    private final EmailChangeService emailChange;

    public AccountEmailController(EmailChangeService emailChange) {
        this.emailChange = emailChange;
    }

    @Operation(summary = "Send the code that starts an email change to the CURRENT address (only for accounts without a password; 409 PASSWORD_REAUTH_REQUIRED otherwise)")
    @PostMapping("/code")
    @PreAuthorize(SELF)
    @ResponseStatus(HttpStatus.ACCEPTED)
    public MessageResponse sendCurrentEmailCode(@PathVariable UUID accountId, HttpServletRequest http) {
        emailChange.sendCurrentEmailCode(accountId, ClientIp.of(http));
        return new MessageResponse("A confirmation code has been sent to your current email address.");
    }

    @Operation(summary = "Ask to change the email: re-authenticate (currentPassword, or code for accounts without a password) and a 6-digit code goes to the new address. "
            + "Answers 202 the same whether or not the new address is already used")
    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize(SELF)
    @ResponseStatus(HttpStatus.ACCEPTED)
    public MessageResponse request(@PathVariable UUID accountId, @Valid @RequestBody EmailChangeRequest request, HttpServletRequest http) {
        emailChange.request(accountId, request, ClientIp.of(http));
        return new MessageResponse("If the address can be used, a code has been sent to it.");
    }

    @Operation(summary = "Confirm the new address with the code. The email is changed and verified, every other session ends, the old address gets a notice")
    @PostMapping(path = "/confirm", consumes = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize(SELF)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void confirm(@PathVariable UUID accountId, @Valid @RequestBody VerifyCodeRequest request, HttpServletRequest http) {
        emailChange.confirm(accountId, request.code(), ClientIp.of(http));
    }
}
