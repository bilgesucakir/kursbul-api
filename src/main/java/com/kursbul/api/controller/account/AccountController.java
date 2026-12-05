package com.kursbul.api.controller.account;

import com.kursbul.api.dto.account.AccountResponse;
import com.kursbul.api.dto.account.ChangePasswordRequest;
import com.kursbul.api.dto.account.DeleteAccountRequest;
import com.kursbul.api.dto.account.UpdateProfileRequest;
import com.kursbul.api.dto.account.VerifyCodeRequest;
import com.kursbul.api.dto.auth.MessageResponse;
import com.kursbul.api.service.account.AccountDeletionService;
import com.kursbul.api.service.account.AccountService;
import com.kursbul.api.service.account.EmailVerificationService;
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
 * Account endpoints. No "/me": the id is in the path and every method checks it with {@code @access}.
 * Which of them an unverified account may call is decided in SecurityConfig (the allow-list).
 */
@Tag(name = "Accounts", description = "The signed-in account: read, verify email, change password, delete")
@RestController
@RequestMapping(path = "/api/v1/accounts/{accountId}", produces = MediaType.APPLICATION_JSON_VALUE)
public class AccountController {

    private final AccountService accountService;
    private final EmailVerificationService verificationService;
    private final AccountDeletionService deletionService;

    public AccountController(AccountService accountService, EmailVerificationService verificationService,
                             AccountDeletionService deletionService) {
        this.accountService = accountService;
        this.verificationService = verificationService;
        this.deletionService = deletionService;
    }

    @Operation(summary = "Get an account (self or admin)")
    @GetMapping
    @PreAuthorize("@access.isSelfOrAdmin(#accountId)")
    public AccountResponse get(@PathVariable UUID accountId) {
        return accountService.get(accountId);
    }

    @Operation(summary = "Update the profile: names, phone, home location (self only, full replace)")
    @PutMapping(path = "/profile", consumes = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize("@access.isSelf(#accountId)")
    public AccountResponse updateProfile(@PathVariable UUID accountId, @Valid @RequestBody UpdateProfileRequest request) {
        return accountService.updateProfile(accountId, request);
    }

    @Operation(summary = "Confirm the email with the 6-digit code")
    @PostMapping(path = "/email-verification/confirm", consumes = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize("@access.isSelf(#accountId)")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void confirmEmail(@PathVariable UUID accountId, @Valid @RequestBody VerifyCodeRequest request, HttpServletRequest http) {
        verificationService.confirm(accountId, request.code(), ClientIp.of(http));
    }

    @Operation(summary = "Send a new email verification code")
    @PostMapping("/email-verification/resend")
    @PreAuthorize("@access.isSelf(#accountId)")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public MessageResponse resendVerification(@PathVariable UUID accountId, HttpServletRequest http) {
        verificationService.resend(accountId, ClientIp.of(http));
        return new MessageResponse("If the email is not verified yet, a new code has been sent.");
    }

    @Operation(summary = "Send the code that confirms account deletion")
    @PostMapping("/deletion-code")
    @PreAuthorize("@access.isSelf(#accountId)")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public MessageResponse sendDeletionCode(@PathVariable UUID accountId, HttpServletRequest http) {
        verificationService.sendDeletionCode(accountId, deletionService.hasPassword(accountId), ClientIp.of(http));
        return new MessageResponse("A confirmation code has been sent.");
    }

    @Operation(summary = "Delete the account")
    @DeleteMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize("@access.isSelf(#accountId)")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable UUID accountId, @Valid @RequestBody(required = false) DeleteAccountRequest request,
                       HttpServletRequest http) {
        deletionService.delete(accountId, request, ClientIp.of(http));
    }

    @Operation(summary = "Log out everywhere (revoke all refresh tokens)")
    @PostMapping("/sessions/revoke-all")
    @PreAuthorize("@access.isSelf(#accountId)")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void revokeAllSessions(@PathVariable UUID accountId) {
        accountService.revokeAllSessions(accountId);
    }

    @Operation(summary = "Change the password")
    @PutMapping(path = "/password", consumes = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize("@access.isSelf(#accountId)")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void changePassword(@PathVariable UUID accountId, @Valid @RequestBody ChangePasswordRequest request, HttpServletRequest http) {
        accountService.changePassword(accountId, request, ClientIp.of(http));
    }
}
