package com.kursbul.api.dto.account;

import com.kursbul.api.util.Text;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Starts an email change (doc 13). {@code newEmail} gets the same rules as the sign-up email. Re-authentication: an account
 * with a password sends {@code currentPassword}; an account without one (Google / Apple only) sends {@code code}, the
 * EMAIL_CHANGE_OLD code mailed to its current address by {@code POST .../email-change/code}.
 */
public record EmailChangeRequest(
        @NotBlank @Email @Pattern(regexp = Text.EMAIL) @Size(max = 254) String newEmail,
        @Size(max = 128) String currentPassword,
        @Pattern(regexp = "^[0-9]{6}$") String code) {

    public EmailChangeRequest {
        newEmail = Text.normalizeEmail(newEmail);
        code = Text.trimToNull(code);
    }

    @Override
    public String toString() {
        return "EmailChangeRequest[hidden]";
    }
}
