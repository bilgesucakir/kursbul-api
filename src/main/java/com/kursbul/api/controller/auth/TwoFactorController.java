package com.kursbul.api.controller.auth;

import com.kursbul.api.dto.auth.TwoFactorCodeRequest;
import com.kursbul.api.dto.auth.TwoFactorConfirmResponse;
import com.kursbul.api.dto.auth.TwoFactorEnrolmentResponse;
import com.kursbul.api.dto.auth.TwoFactorStatusResponse;
import com.kursbul.api.service.auth.AdminTwoFactorService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Enrolment of the two-factor sign-in of an admin (docs 13 and 23). The routes are under the account (no {@code /me}) and are for the
 * admin's own account only: the caller must be that account and of type ADMIN (anyone else is 403 {@code FORBIDDEN}). They are not under
 * {@code /api/v1/admin}, so an admin without 2FA can reach them. There is no route to turn 2FA off: that is SQL by the database owner.
 */
@Tag(name = "Admin two-factor", description = "Enrol and confirm TOTP two-factor sign-in for the admin's own account")
@RestController
@RequestMapping(path = "/api/v1/accounts/{accountId}/two-factor", produces = MediaType.APPLICATION_JSON_VALUE)
@PreAuthorize("@access.isSelf(#accountId) and @access.isAdmin()")
public class TwoFactorController {

    private final AdminTwoFactorService twoFactor;

    public TwoFactorController(AdminTwoFactorService twoFactor) {
        this.twoFactor = twoFactor;
    }

    @Operation(summary = "Is two-factor on, is an enrolment waiting for its first code, how many recovery codes are left")
    @GetMapping
    public TwoFactorStatusResponse status(@PathVariable UUID accountId) {
        return twoFactor.status(accountId);
    }

    @Operation(summary = "Start enrolment: a new secret, shown once (otpauth address for the QR code and the Base32 text). 409 TWO_FACTOR_ALREADY_ENABLED")
    @PostMapping("/enrolment")
    @ResponseStatus(HttpStatus.CREATED)
    public TwoFactorEnrolmentResponse startEnrolment(@PathVariable UUID accountId) {
        return twoFactor.startEnrolment(accountId);
    }

    @Operation(summary = "Confirm with the first code: two-factor is on and the one-time recovery codes are shown once. 400 INVALID_TWO_FACTOR_CODE, 409 TWO_FACTOR_NOT_STARTED")
    @PostMapping(path = "/confirm", consumes = MediaType.APPLICATION_JSON_VALUE)
    public TwoFactorConfirmResponse confirm(@PathVariable UUID accountId, @Valid @RequestBody TwoFactorCodeRequest request) {
        return twoFactor.confirm(accountId, request.code());
    }
}
