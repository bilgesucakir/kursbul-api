package com.kursbul.api.dto.auth;

import com.kursbul.api.util.Text;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record PasswordResetConfirmRequest(
        @NotBlank @Email @Pattern(regexp = Text.EMAIL) @Size(max = 254) String email,
        @NotBlank @Pattern(regexp = "^[0-9]{6}$") String code,
        @NotBlank @Size(max = 128) String newPassword) {

    public PasswordResetConfirmRequest {
        email = Text.normalizeEmail(email);
        code = Text.trim(code);
    }

    @Override
    public String toString() {
        return "PasswordResetConfirmRequest[hidden]";
    }
}
